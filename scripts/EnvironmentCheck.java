package com.fincore.api.service;

import java.util.Map;
import org.springframework.core.env.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

public class EnvironmentCheck extends CodeDelivery {
    @Override RestClient client(){throw new AssertionError("Network attempt");}
    @Override void reserve(boolean sms){throw new AssertionError("Budget spent");}
    void set(String name,Object value)throws Exception{
        var field=CodeDelivery.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(this,value);
    }
    static DeploymentMode mode(String profile,boolean hosted){
        var env=new StandardEnvironment();
        env.setActiveProfiles(profile);
        env.getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("RENDER",hosted)));
        return new DeploymentMode(env);
    }
    public static void main(String[] args)throws Exception{
        for(String name:new String[]{"prod","production","demo"}){
            try{mode(name,name.equals("demo"));throw new AssertionError("unsafe startup");}
            catch(IllegalStateException expected){}
        }
        var c=new EnvironmentCheck();
        c.set("mailbox","");c.set("from","sender@example.com");c.set("emailKey","fixture");
        c.set("sid","AC"+"1".repeat(32));c.set("token","fixture");c.set("verifyService","VA"+"2".repeat(32));
        for(String name:new String[]{"test","dev","demo"}){
            c.set("mode",mode(name,false));
            if(c.smsReady()||c.emailReady()||c.useVerify())throw new AssertionError();
            for(boolean sms:new boolean[]{false,true}){
                try{c.send("synthetic","000000",sms,"login","fixture");throw new AssertionError();}
                catch(ResponseStatusException expected){if(expected.getStatusCode().value()!=503)throw expected;}
            }
        }
        c.set("mode",mode("pilot",true));c.set("hosted",true);c.set("mailbox","forbidden");c.set("emailKey","");
        if(c.local()||!c.smsReady()||c.emailReady())throw new AssertionError();
        System.out.println("PASS profile locks, sandbox provider isolation, missing email and hosted mailbox guard");
    }
}
