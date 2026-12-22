package com.fincore.api.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

// No network or real credentials. Assert every workflow uses the intended recipient.
public class VerifyEmailCheck extends CodeDelivery {
    String recipient;
    boolean brevo;
    int calls;
    @Override boolean sandbox(){return false;}
    @Override void reserve(boolean sms){if(sms)throw new AssertionError();}
    @Override RestClient client(){
        return RestClient.builder().requestInterceptor((req,bytes,unused)->{
            String expected=brevo?"https://api.brevo.com/v3/smtp/email":"https://api.resend.com/emails";
            String json=new String(bytes,StandardCharsets.UTF_8);
            if(!expected.equals(req.getURI().toString()) || !json.contains(recipient)
                || !json.contains("sender@example.com") || !json.contains("012345")
                || !req.getHeaders().containsHeader(brevo?"api-key":"Authorization"))
                throw new AssertionError("Incorrect email request");
            calls++;
            return new ClientHttpResponse(){
                public HttpStatusCode getStatusCode(){return HttpStatus.CREATED;}
                public String getStatusText(){return "Created";}
                public void close(){}
                public HttpHeaders getHeaders(){return new HttpHeaders();}
                public InputStream getBody(){return InputStream.nullInputStream();}
            };
        }).build();
    }
    void set(String name,String value)throws Exception{
        var f=CodeDelivery.class.getDeclaredField(name);f.setAccessible(true);f.set(this,value);
    }
    public static void main(String[] args)throws Exception{
        var t=new VerifyEmailCheck();
        t.set("mailbox","");t.set("from","sender@example.com");t.set("emailKey","");
        if(t.emailReady())throw new AssertionError();
        t.set("emailKey","mock");
        for(boolean mode:new boolean[]{false,true}){
            t.brevo=mode;
            t.set("brevoKey",mode?"mock":"");
            for(String step:new String[]{"email","login","reset"}){
                t.recipient="person"+t.calls+"@example.org";
                t.send(t.recipient,step.equals("reset")?"01234567":"012345",false,step,"unused");
            }
        }
        if(t.calls!=6)throw new AssertionError();
        System.out.println("PASS six email requests across both providers");
    }
}
