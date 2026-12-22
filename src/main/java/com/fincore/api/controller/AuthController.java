package com.fincore.api.controller;

import com.fincore.api.dto.*;
import com.fincore.api.repository.UserAccountRepository;
import com.fincore.api.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping({"/api/auth","/api/v1/auth"})
public class AuthController {
    private final JdbcTemplate db;
    private final AuthService auth;
    private final UserAccountRepository users;
    private final CodeDelivery delivery;
    private final SecureRandom random=new SecureRandom();
    @Value("${fincore.jwt.secret}") private String secret;

    @Value("${FINCORE_PILOT_LIMIT:0}") private int pilotLimit;
    @Value("${FINCORE_INVITED:}") private String invited;
    @Value("${FINCORE_PRIVATE_PROXY:false}") private boolean behindEdge;

    @Value("${FINCORE_REGISTRATION:legacy}") private String registration;

    @GetMapping("/bootstrap")
    public Map<String,Object> bootstrap(){
        return Map.of("contract",1, "environment",delivery.local()?"LOCAL_DEMO":"PILOT",
            "smsConfigured",delivery.smsReady(),"emailConfigured",delivery.emailReady(),
            "identityEvidence","UNAVAILABLE","moneyMovement","SIMULATED_ONLY");
    }

    private boolean permitted(String phone) {
        return switch (registration.strip().toLowerCase(Locale.ROOT)) {
            case "open" -> true;
            case "legacy", "invite" -> (registration.equalsIgnoreCase("legacy") && invited.isBlank())
                || Arrays.stream(invited.split(",")).map(String::strip).anyMatch(phone.substring(3)::equals);
            default -> false;
        };
    }

    private void checkSeat(boolean finalizing){
        if(pilotLimit<=0)return;
        // At READ_COMMITTED count after acquiring the lock so prior commits are visible.
        if(finalizing)db.execute("SELECT pg_advisory_xact_lock(600310027)");
        long count=db.queryForObject("SELECT count(*) FROM user_accounts WHERE role='BORROWER'",Long.class);
        if(count>pilotLimit||(!finalizing&&count==pilotLimit))
            throw new ResponseStatusException(HttpStatusCode.valueOf(423),"Pilot full");
    }
    public AuthController(JdbcTemplate db,AuthService auth,UserAccountRepository users,CodeDelivery delivery){
        this.db=db;this.auth=auth;this.users=users;this.delivery=delivery;
    }
    public record Form(@NotBlank @Size(max=16) String action, UUID flow,
            @Size(max=254) String identifier, @Email @Size(max=254) String email,
            @Size(max=72) String password, @Pattern(regexp="[0-9]{6}") String code){}
    private record State(UUID id,String stage,String mobile,String email,UUID owner,Integer version,String digest){}
    private String sign(String text){
        try {
            Mac m=Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(Base64.getDecoder().decode(secret),"HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(("fincore-flow:"+text).getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    private String mobile(String raw){
        String n=raw.replaceAll("[ ()-]","");
        if(!n.matches("(?:[+]91)?[6-9][0-9]{9}"))throw new ResponseStatusException(BAD_REQUEST);
        return "+91"+n.substring(n.length()-10);
    }
    private void limit(String key,int seconds,int max){
        int n=db.update("""
            INSERT INTO delivery_limit(bucket,last_send,window_start,sent) VALUES(?,now(),now(),1)
            ON CONFLICT(bucket) DO UPDATE SET last_send=now(),
              sent=CASE WHEN delivery_limit.window_start<now()-interval '1 hour' THEN 1 ELSE delivery_limit.sent+1 END,
              window_start=CASE WHEN delivery_limit.window_start<now()-interval '1 hour' THEN now() ELSE delivery_limit.window_start END
            WHERE delivery_limit.last_send<=now()-make_interval(secs=>?)
              AND (delivery_limit.sent<? OR delivery_limit.window_start<now()-interval '1 hour')
            """,sign(key),seconds,max);
        if(n==0)throw new ResponseStatusException(TOO_MANY_REQUESTS);
    }

    private Object next(String stage,String phone,String email,UUID owner,Integer version,String client){
        UUID id=UUID.randomUUID();
        boolean challenge=!stage.equals("address")&&!stage.equals("password");
        boolean sms=phone!=null&&!stage.equals("email");
        String code=challenge?String.format(Locale.ROOT,"%06d",random.nextInt(1000000)):null;
        String proof=challenge?sign(id+":"+stage+":"+code):null;
        if(challenge){
            String to=sms?phone:email;
            limit("client:"+client,0,120);
            if(sms && delivery.useVerify()){
                // Verify may reuse an active token. Keep only one purpose per phone.
                limit("verify:"+to,60,6);
                if(Boolean.TRUE.equals(db.queryForObject("""
                    select exists(select 1 from identity_flow where mobile=? and digest like 'verify:%'
                        and stage<>? and expires_at>clock_timestamp())
                    """,Boolean.class,to,stage)))throw new ResponseStatusException(TOO_MANY_REQUESTS);
                db.update("delete from identity_flow where mobile=? and digest like 'verify:%'",to);
                proof="verify:"+delivery.startSms(to);
            } else {
                limit("recipient:"+stage+":"+to,60,6);
                delivery.send(to,code,sms,stage,id.toString());
            }
        }
        db.update("""
            INSERT INTO identity_flow(id,stage,mobile,email,user_id,version,digest,expires_at)
            VALUES(?,?,?,?,?,?,?,clock_timestamp()+interval '5 minutes')
            """,id,stage,phone,email,owner,version,proof);
        return Map.of("flow",id,"stage",stage,"local",delivery.local(),"channel",sms?"SMS":"email");
    }
    private boolean taken(String phone,String email){
        return Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from user_accounts where verified_mobile=? or email=?)",Boolean.class,phone,email));
    }
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<Void> conflict(){return ResponseEntity.status(CONFLICT).build();}

    @PostMapping("/flow")
    @Transactional
    public Object flow(@Valid @RequestBody Form f,HttpServletRequest req,@AuthenticationPrincipal Jwt jwt){
        String client=req.getRemoteAddr();
        if(behindEdge){
            String edge=req.getHeader("X-FinCore-Client");
            if(edge==null||!edge.matches("[0-9a-fA-F:.]{2,45}"))throw new ResponseStatusException(FORBIDDEN);
            client=edge;
        }
        String input=Objects.toString(f.identifier(),"").trim().toLowerCase(Locale.ROOT);
        String pw=Objects.toString(f.password(),"");
        db.update("delete from identity_flow where expires_at<now()");
        db.update("delete from delivery_limit where bucket not like 'daily:%' and last_send<now()-interval '2 hours'");
        if(f.action().equals("signup")||f.action().equals("link")){
            String phone=mobile(input);
            if(!permitted(phone))
                throw new ResponseStatusException(FORBIDDEN);
            if(f.action().equals("signup")){
                checkSeat(false);
                if(!delivery.emailReady() || !delivery.smsReady())
                    return ResponseEntity.status(SERVICE_UNAVAILABLE).body(Map.of(
                        "code","SIGNUP_DELIVERY_UNAVAILABLE","retryable",false));
                return next("phone",phone,null,null,null,client);
            }
            if(jwt==null)throw new ResponseStatusException(UNAUTHORIZED);
            UUID owner=UUID.fromString(jwt.getSubject());
            return next("link",phone,null,owner,((Number)jwt.getClaim("ver")).intValue(),client);
        }
        if(f.action().equals("login")){
            if(pw.isBlank()||pw.getBytes(StandardCharsets.UTF_8).length>72)throw new ResponseStatusException(BAD_REQUEST);
            String phone=input.contains("@")?null:mobile(input);
            String email=phone==null?input:db.queryForList("select email from user_accounts where verified_mobile=?",String.class,phone)
                .stream().findFirst().orElse("unknown-"+sign(phone)+"@invalid.invalid");
            var u=auth.checkPassword(new LoginRequest(email,pw),client);
            return next("login",phone,email,u.getId(),u.getTokenVersion(),client);
        }
        if(f.flow()==null)throw new ResponseStatusException(BAD_REQUEST);
        var states=db.query("""
            select * from identity_flow where id=? and expires_at>clock_timestamp() and tries<5 for update
            """,(r,i)->new State(r.getObject("id",UUID.class),r.getString("stage"),r.getString("mobile"),
                    r.getString("email"),r.getObject("user_id",UUID.class),r.getObject("version",Integer.class),r.getString("digest")),f.flow());
        if(states.isEmpty())throw new ResponseStatusException(GONE);
        State s=states.getFirst();
        if(s.stage.equals("link")&&(jwt==null||!s.owner.toString().equals(jwt.getSubject())))throw new ResponseStatusException(UNAUTHORIZED);
        if(f.action().equals("resend")&&s.digest!=null){
            db.update("delete from identity_flow where id=?",s.id);
            return next(s.stage,s.mobile,s.email,s.owner,s.version,client);
        }
        if(s.digest!=null){
            if(!f.action().equals("verify")||f.code()==null)throw new ResponseStatusException(BAD_REQUEST);
            boolean accepted=s.digest.startsWith("verify:")
                    ? s.mobile!=null && delivery.checkSms(s.mobile,s.digest.substring(7),f.code())
                    : MessageDigest.isEqual(s.digest.getBytes(StandardCharsets.US_ASCII),
                            sign(s.id+":"+s.stage+":"+f.code()).getBytes(StandardCharsets.US_ASCII));
            if(!accepted){
                db.update("update identity_flow set tries=tries+1 where id=?",s.id);
                return ResponseEntity.badRequest().build();
            }
        }
        db.update("delete from identity_flow where id=?",s.id);
        switch(s.stage){
            case "phone":
                if(taken(s.mobile,null))return ResponseEntity.status(CONFLICT).build();
                return next("address",s.mobile,null,null,null,client);
            case "address":
                if(!"email".equals(f.action())||f.email()==null||f.email().isBlank()||!f.email().contains("@"))throw new ResponseStatusException(BAD_REQUEST);
                return next("email",s.mobile,f.email().toLowerCase(Locale.ROOT),null,null,client);
            case "email":
                if(taken(s.mobile,s.email))return ResponseEntity.status(CONFLICT).build();
                return next("password",s.mobile,s.email,null,null,client);
            case "password":
                if(!Set.of("create","createSession").contains(f.action())||pw.isBlank()||pw.length()<10||pw.getBytes(StandardCharsets.UTF_8).length>72)throw new ResponseStatusException(BAD_REQUEST);
                UUID id=auth.register(new RegisterRequest(s.email,pw));
                checkSeat(true);
                db.update("update user_accounts set verified_mobile=? where id=?",s.mobile,id);
                db.update("insert into account_preferences(user_id,verified_at) values(?,now())",id);
                if("createSession".equals(f.action()))return auth.issue(users.findById(id).orElseThrow());
                return Map.of("stage","created");
            case "link":
                int changed=db.update("update user_accounts set verified_mobile=? where id=? and token_version=? and status='ACTIVE' and verified_mobile is null",s.mobile,s.owner,s.version);
                return changed==1?Map.of("stage","linked"):ResponseEntity.status(CONFLICT).build();
            case "login":
                var user=users.findByIdForUpdate(s.owner).orElseThrow(()->new ResponseStatusException(UNAUTHORIZED));
                if(!"ACTIVE".equals(user.getStatus())||user.getTokenVersion()!=s.version||!user.getEmail().equals(s.email))
                    return ResponseEntity.status(UNAUTHORIZED).build();
                if(s.mobile==null)db.update("insert into account_preferences(user_id,verified_at) values(?,now()) on conflict(user_id) do update set verified_at=now()",s.owner);
                return auth.issue(user);
            default:throw new ResponseStatusException(BAD_REQUEST);
        }
    }
}
