package com.fincore.api.service;
import java.net.URI;
import org.springframework.web.server.ResponseStatusException;

public class VerifyGoogleCheck extends VerifyEmailCheck {
    String id;
    int test;
    @Override Reply exchange(URI uri,String body){
        if(body!=null){
            id=body.split("\n")[2];
            if(test==0)System.out.println(java.util.Base64.getEncoder().encodeToString(body.getBytes()));
            return new Reply(302,test==1?"https://evil.example.org/":"https://script.googleusercontent.com/macros/echo","");
        }
        if(!uri.getHost().equals("script.googleusercontent.com"))throw new AssertionError();
        return new Reply(200,"",test==2?"rejected":"sent-"+id);
    }
    public static void main(String[] args)throws Exception{
        var t=new VerifyGoogleCheck();
        t.set("mailbox","");t.set("from","");t.set("emailKey","");
        t.set("mailSecret","a".repeat(64));
        t.set("mailUrl","https://example.org/exec");
        if(t.emailReady())throw new AssertionError();
        t.set("mailUrl","https://script.google.com/macros/s/"+"b".repeat(60)+"/exec");
        if(!t.emailReady())throw new AssertionError();
        for(String stage:new String[]{"email","login","reset","verify"})
            t.send("example@example.org",stage.equals("reset")||stage.equals("verify")?"01234567":"012345",false,stage,"");
        for(t.test=1;t.test<=2;t.test++){
            try{t.send("example@example.org","012345",false,"email","");throw new AssertionError();}
            catch(ResponseStatusException ex){if(ex.getStatusCode().value()!=503)throw ex;}
        }
    }
}
