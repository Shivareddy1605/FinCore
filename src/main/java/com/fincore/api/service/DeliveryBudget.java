package com.fincore.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DeliveryBudget {
    private final JdbcTemplate db;
    @Value("${FINCORE_SMS_DAILY_LIMIT:200}") private int smsLimit;
    @Value("${FINCORE_EMAIL_DAILY_LIMIT:250}") private int emailLimit;

    public DeliveryBudget(JdbcTemplate db) { this.db = db; }

    // Commit before calling the provider. Timeouts and rejected sends count too.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reserve(boolean sms) {
        int max = sms ? smsLimit : emailLimit;
        if (max <= 0 || db.update("""
            insert into delivery_limit(bucket,last_send,window_start,sent)
            values(?,now(),date_trunc('day',now(),'UTC'),1)
            on conflict(bucket) do update set last_send=now(), window_start=excluded.window_start,
                sent=case when delivery_limit.window_start < excluded.window_start then 1 else delivery_limit.sent+1 end
            where delivery_limit.window_start < excluded.window_start or delivery_limit.sent < ?
            """, sms ? "daily:sms" : "daily:email", max) == 0)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }
}
