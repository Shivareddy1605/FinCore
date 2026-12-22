package com.fincore.api.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

// Standalone contract check. Intercepts every request without network access.
public class VerifySmsCheck extends CodeDelivery {
    static final String VA="VA"+"a".repeat(32), VE="VE"+"b".repeat(32), PHONE="+917000000001";
    String status="pending";
    int http=200;
    boolean check;
    @Override boolean sandbox(){return false;}
    @Override void reserve(boolean sms){}
    @Override RestClient client(){
        return RestClient.builder().requestInterceptor((req,bytes,unused)->{
            var url="https://verify.twilio.com/v2/Services/"+VA+"/"+(check?"VerificationCheck":"Verifications");
            var form="To=%2B917000000001&"+(check?"Code=012345":"Channel=sms");
            if(!url.equals(req.getURI().toString())||!form.equals(new String(bytes,StandardCharsets.UTF_8)))
                throw new AssertionError("Unexpected Verify request");
            return new ClientHttpResponse(){
                public HttpStatusCode getStatusCode(){return HttpStatusCode.valueOf(http);}
                public String getStatusText(){return "fixture";}
                public void close(){}
                public HttpHeaders getHeaders(){var h=new HttpHeaders();h.setContentType(MediaType.APPLICATION_JSON);return h;}
                public InputStream getBody(){
                    String json="""
                        {"to":"%s","sid":"%s","service_sid":"%s","channel":"sms","status":"%s"}
                        """.formatted(PHONE,VE,VA,status);
                    return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
                }
            };
        }).build();
    }
    void set(String field,String value)throws Exception{
        var f=CodeDelivery.class.getDeclaredField(field);f.setAccessible(true);f.set(this,value);
    }
    public static void main(String[] args)throws Exception{
        var t=new VerifySmsCheck();
        t.set("mailbox","");t.set("sid","AC"+"c".repeat(32));t.set("verifyService",VA);t.set("token","fake");
        if(!VE.equals(t.startSms(PHONE)))throw new AssertionError();
        t.check=true;
        if(t.checkSms(PHONE,VE,"012345"))throw new AssertionError();
        t.status="approved";
        if(t.checkSms(PHONE,"VE"+"d".repeat(32),"012345")||!t.checkSms(PHONE,VE,"012345"))throw new AssertionError();
        for(int code:new int[]{404,429,401,500}){
            t.http=code;
            try{t.checkSms(PHONE,VE,"012345");throw new AssertionError();}
            catch(ResponseStatusException ex){
                if(ex.getStatusCode().value()!=(code==404?410:code==429?429:503))throw new AssertionError();
            }
        }
        System.out.println("Verify checks passed");
    }
}
