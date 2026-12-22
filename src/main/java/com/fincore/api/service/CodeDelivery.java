package com.fincore.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.util.*;

@Service
public class CodeDelivery {
    @Value("${FINCORE_LOCAL_MAILBOX:}") private String mailbox;
    @Value("${RESEND_API_KEY:}") private String emailKey;
    @Value("${FINCORE_FROM:}") private String from;
    @Value("${TWILIO_ACCOUNT_SID:}") private String sid;
    @Value("${TWILIO_AUTH_TOKEN:}") private String token;
    @Value("${TWILIO_FROM:}") private String sender;

    @Value("${TWILIO_VERIFY_SERVICE_SID:}") private String verifyService;

    @Value("${BREVO_API_KEY:}") private String brevoKey = "";
    @Value("${RENDER:false}") private boolean hosted;
    @org.springframework.beans.factory.annotation.Autowired private DeliveryBudget budget;

    @org.springframework.beans.factory.annotation.Autowired private DeploymentMode mode;

    boolean sandbox(){return mode.sandbox();}

    public boolean smsReady(){
        return local() || (!sandbox() && sid.matches("AC[0-9a-fA-F]{32}") && !token.isBlank()
            && (verifyService.isBlank() ? !sender.isBlank() : verifyService.matches("VA[0-9a-fA-F]{32}")));
    }

    @Value("${FINCORE_MAIL_URL:}") private String mailUrl = "";
    @Value("${FINCORE_MAIL_SECRET:}") private String mailSecret = "";

    boolean googleReady(){
        return mailUrl.matches("https://script[.]google[.]com/macros/s/[A-Za-z0-9_-]{20,256}/exec")
            && mailSecret.matches("[A-Za-z0-9_-]{32,128}");
    }

    static final java.net.http.HttpClient googleClient = java.net.http.HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(4))
        .followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();

    record Reply(int status, String location, String body) {}

    Reply exchange(java.net.URI uri, String data) throws Exception {
        var request = java.net.http.HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofSeconds(10));
        if(data != null) request.header("Content-Type","text/plain; charset=utf-8")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(data));
        var response = googleClient.send(request.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(),response.headers().firstValue("Location").orElse(""),response.body());
    }

    private void googleMail(String to,String stage,String code) throws Exception {
        String id = UUID.randomUUID().toString();
        String data = String.join("\n",Long.toString(System.currentTimeMillis()),id,stage,code,to);
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        var utf8 = java.nio.charset.StandardCharsets.UTF_8;
        mac.init(new javax.crypto.spec.SecretKeySpec(mailSecret.getBytes(utf8),"HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(data.getBytes(utf8)));
        Reply reply = exchange(java.net.URI.create(mailUrl),signature+"\n"+data);
        // ContentService redirects to a one-time result URL. Never forward the POST.
        if(reply.status()==302 || reply.status()==303){
            var url = java.net.URI.create(reply.location());
            if(!"https".equals(url.getScheme()) || !"script.googleusercontent.com".equals(url.getRawAuthority()))
                throw new IllegalStateException();
            reply = exchange(url,null);
        }
        if(reply.status()!=200 || !("sent-"+id).equals(reply.body())) throw new IllegalStateException();
    }

    public boolean emailReady(){
        return local() || (!sandbox() && (googleReady() || (!from.isBlank() && (!brevoKey.isBlank() || !emailKey.isBlank()))));
    }

    public boolean useVerify(){ return !sandbox() && !local() && !verifyService.isBlank(); }

    RestClient client(){
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(8000);
        return RestClient.builder().requestFactory(factory).build();
    }

    private Map<?,?> verifyRequest(String path,String phone,String code){
        if(!useVerify() || !verifyService.matches("VA[0-9a-fA-F]{32}") ||
                !sid.matches("AC[0-9a-fA-F]{32}") || token.isBlank())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var params=new LinkedMultiValueMap<String,String>();
        params.add("To",phone);
        if(code==null)params.add("Channel","sms");
        else params.add("Code",code);
        try {
            Map<?,?> reply=client().post().uri("https://verify.twilio.com/v2/Services/"+verifyService+"/"+path)
                .headers(h->h.setBasicAuth(sid,token)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(params).retrieve().body(Map.class);
            if(reply==null || !phone.equals(reply.get("to")) || !verifyService.equals(reply.get("service_sid"))
                    || !"sms".equals(reply.get("channel"))) throw new IllegalStateException();
            return reply;
        } catch(org.springframework.web.client.RestClientResponseException e){
            if(e.getStatusCode().value()==429)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            if(code!=null && e.getStatusCode().value()==404)throw new ResponseStatusException(HttpStatus.GONE);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } catch(Exception e){
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public String startSms(String phone){
        if(!useVerify())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        reserve(true);
        var reply=verifyRequest("Verifications",phone,null);
        if(!"pending".equals(reply.get("status")) || !(reply.get("sid") instanceof String id)
                || !id.matches("VE[0-9a-fA-F]{32}"))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        return id;
    }

    public boolean checkSms(String phone,String id,String code){
        var reply=verifyRequest("VerificationCheck",phone,code);
        return id.equals(reply.get("sid")) && "approved".equals(reply.get("status"));
    }

    public boolean local(){return !hosted && !mailbox.isBlank();}

    void reserve(boolean sms){budget.reserve(sms);}

    public void send(String destination,String code,boolean sms,String stage,String fileId) {
        String title=switch(stage){
            case "login" -> "Sign in to FinCore";
            case "reset" -> "Reset your FinCore password";
            default -> "Verify your FinCore contact";
        };
        String body=title+". Your code is "+code+". It expires in "+(stage.equals("reset")||stage.equals("verify")?10:5)+" minutes. Never share it.";
        try {
            if(local()){
                var dir=Files.createDirectories(Path.of(mailbox));
                Files.writeString(dir.resolve(fileId+"-"+stage+".txt"),destination+"\n"+body);
                return;
            }
            if(sandbox())throw new IllegalStateException();
            if(!sms && !emailReady())throw new IllegalStateException();
            reserve(sms);
            var client=client();
            if(sms){
                if(!sid.matches("AC[0-9a-fA-F]{32}")||sender.isBlank()||token.isBlank())throw new IllegalStateException();
                var params=new LinkedMultiValueMap<String,String>();
                params.add("From",sender);
                params.add("To",destination);
                params.add("Body",body);
                client.post().uri("https://api.twilio.com/2010-04-01/Accounts/"+sid+"/Messages.json")
                    .headers(h->h.setBasicAuth(sid,token)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(params).retrieve().toBodilessEntity();
            } else if(googleReady()){
                googleMail(destination,stage,code);
            } else if(!brevoKey.isBlank()){
                client.post().uri("https://api.brevo.com/v3/smtp/email")
                    .header("api-key",brevoKey).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("sender",Map.of("name","FinCore","email",from),
                        "to",List.of(Map.of("email",destination)),"subject",title,"textContent",body))
                    .retrieve().toBodilessEntity();
            } else {
                if(emailKey.isBlank()||from.isBlank())throw new IllegalStateException();
                client.post().uri("https://api.resend.com/emails")
                    .headers(h->h.setBearerAuth(emailKey)).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("from",from,"to",List.of(destination),"subject",title,"text",body))
                    .retrieve().toBodilessEntity();
            }
        }catch(ResponseStatusException ex){throw ex;}
        catch(Exception ex){ throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Code delivery unavailable"); }
    }
}
