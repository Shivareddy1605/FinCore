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

    public boolean local(){return !mailbox.isBlank();}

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
            var factory=new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(3000);
            factory.setReadTimeout(6000);
            var client=RestClient.builder().requestFactory(factory).build();
            if(sms){
                if(!sid.matches("AC[0-9a-fA-F]{32}")||sender.isBlank()||token.isBlank())throw new IllegalStateException();
                var params=new LinkedMultiValueMap<String,String>();
                params.add("From",sender);
                params.add("To",destination);
                params.add("Body",body);
                client.post().uri("https://api.twilio.com/2010-04-01/Accounts/"+sid+"/Messages.json")
                    .headers(h->h.setBasicAuth(sid,token)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(params).retrieve().toBodilessEntity();
            } else {
                if(emailKey.isBlank()||from.isBlank())throw new IllegalStateException();
                client.post().uri("https://api.resend.com/emails")
                    .headers(h->h.setBearerAuth(emailKey)).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("from",from,"to",List.of(destination),"subject",title,"text",body))
                    .retrieve().toBodilessEntity();
            }
        }catch(Exception ex){ throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Code delivery unavailable"); }
    }
}
