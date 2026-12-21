package com.fincore.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import java.security.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@RestController
@RequestMapping("/api")
public class RecoveryController {
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final SecureRandom random=new SecureRandom();
    private final ThreadPoolExecutor delivery=new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(100),Thread.ofPlatform().daemon().factory(),new ThreadPoolExecutor.DiscardPolicy());
    @Value("${RESEND_API_KEY:}") private String apiKey;
    @Value("${FINCORE_FROM:}") private String from;
    @Value("${FINCORE_LOCAL_MAILBOX:}") private String mailbox;
    @Value("${fincore.jwt.secret}") private String pepper;

    public RecoveryController(JdbcTemplate db,PasswordEncoder passwords){
        this.db=db;this.passwords=passwords;
    }
    public record Start(@Email @NotBlank @Size(max=254) String email,@NotNull @Pattern(regexp="reset|verify") String purpose){}
    public record Finish(@Email @NotBlank @Size(max=254) String email,@NotNull @Pattern(regexp="[0-9]{8}") String code,
                         @Size(max=72) String password){}
    private String digest(UUID id,String purpose,String code){
        try {
            Mac h=Mac.getInstance("HmacSHA256");
            h.init(new SecretKeySpec(Base64.getDecoder().decode(pepper),"HmacSHA256"));
            return HexFormat.of().formatHex(h.doFinal(("account-code:"+id+":"+purpose+":"+code).getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static String address(String email){return email.trim().toLowerCase(Locale.ROOT);}

    @PostMapping("/auth/code")
    public ResponseEntity<Void> start(@Valid @RequestBody Start form){
        if(mailbox.isBlank() && (apiKey.isBlank()||from.isBlank()))return ResponseEntity.status(503).build();
        delivery.execute(()->send(address(form.email()),form.purpose()));
        return ResponseEntity.accepted().build();
    }

    private void send(String email,String purpose){
        try {
            List<UUID> users=db.queryForList("SELECT id FROM user_accounts WHERE email=? AND role='BORROWER' AND status='ACTIVE'",UUID.class,email);
            if(users.isEmpty())return;
            UUID id=users.getFirst();
            String code=String.format(Locale.ROOT,"%08d",random.nextInt(100000000));
            String hash=digest(id,purpose,code);
            int updated=db.update("""
                INSERT INTO account_codes(user_id,purpose,digest,expires_at) VALUES (?,?,?,now()+interval '10 minutes')
                ON CONFLICT(user_id,purpose) DO UPDATE SET digest=excluded.digest,sent_at=now(),expires_at=excluded.expires_at,attempts=0
                WHERE account_codes.sent_at < now()-interval '60 seconds'
                """,id,purpose,hash);
            if(updated!=1)return;
            String title=purpose.equals("verify")?"Verify your FinCore email":"Reset your FinCore password";
            String body="Your code is "+code+". It expires in 10 minutes. Never share it. If you did not request this, ignore this email.";
            if(!mailbox.isBlank()){
                Path dir=Files.createDirectories(Path.of(mailbox));
                Files.writeString(dir.resolve(id+"-"+purpose+".txt"),email+"\n"+title+"\n"+body);
                return;
            }
            RestClient.create().post().uri("https://api.resend.com/emails")
                .headers(h->h.setBearerAuth(apiKey)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("from",from,"to",List.of(email),"subject",title,"text",body))
                .retrieve().toBodilessEntity();
        }catch(Exception ex){System.getLogger("FinCore").log(System.Logger.Level.WARNING,"Code delivery failed");}
    }

    @PostMapping({"/auth/reset","/account/verify"})
    @Transactional
    public ResponseEntity<Void> finish(@Valid @RequestBody Finish form,@AuthenticationPrincipal Jwt jwt,
                                        jakarta.servlet.http.HttpServletRequest request){
        boolean reset=request.getRequestURI().endsWith("/reset");
        String purpose=reset?"reset":"verify";
        String pw=form.password();
        if(reset&&(pw==null||pw.isBlank()||pw.length()<10||pw.getBytes(StandardCharsets.UTF_8).length>72))
            return ResponseEntity.badRequest().build();
        var ids=db.queryForList("select id from user_accounts where email=? and role='BORROWER' and status='ACTIVE' for update",UUID.class,address(form.email()));
        if(ids.isEmpty())return ResponseEntity.badRequest().build();
        UUID id=ids.getFirst();
        if(!reset&&(jwt==null||!id.toString().equals(jwt.getSubject())))return ResponseEntity.badRequest().build();
        var hashes=db.queryForList("""
            UPDATE account_codes SET attempts=attempts+1 WHERE user_id=? AND purpose=? AND attempts<5 AND expires_at>now()
            RETURNING digest
            """,String.class,id,purpose);
        if(hashes.isEmpty()||!MessageDigest.isEqual(hashes.getFirst().getBytes(StandardCharsets.UTF_8),
              digest(id,purpose,form.code()).getBytes(StandardCharsets.UTF_8)))return ResponseEntity.badRequest().build();
        db.update("DELETE FROM account_codes WHERE user_id=? AND purpose=?",id,purpose);
        if(reset)db.update("UPDATE user_accounts SET password_hash=?, token_version=token_version+1 WHERE id=?",passwords.encode(pw),id);
        db.update("INSERT INTO account_preferences(user_id,verified_at) VALUES(?,now()) ON CONFLICT(user_id) DO UPDATE SET verified_at=now()",id);
        return ResponseEntity.noContent().build();
    }
}
