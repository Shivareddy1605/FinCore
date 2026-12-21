package com.fincore.api.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.io.*;
import javax.imageio.ImageIO;

@RestController
@RequestMapping("/api/account")
public class AccountController {
    private final JdbcTemplate db;
    public AccountController(JdbcTemplate db){ this.db=db; }

    private UUID active(Jwt jwt){
        UUID id=UUID.fromString(jwt.getSubject());
        if(!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from user_accounts where id=? and role='BORROWER' and status='ACTIVE')",Boolean.class,id)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return id;
    }

    @GetMapping("/profile")
    public Map<String,Object> profile(@AuthenticationPrincipal Jwt jwt){
        return db.queryForMap("""
                SELECT u.email, u.verified_mobile AS mobile, coalesce(p.city,'') AS city, coalesce(p.occupation,'') AS occupation,
                       coalesce(p.photo,'') AS photo, p.verified_at is not null AS verified
                FROM user_accounts u LEFT JOIN account_preferences p ON p.user_id=u.id WHERE u.id=?
                """,active(jwt));
    }

    public record Details(@NotNull @Size(max=80) String city, @NotNull @Size(max=60) String occupation,
                          @NotNull @Size(max=100000) String photo) {}

    private String photo(String input) {
        if(input.isEmpty()) return "";
        try {
            if (!input.startsWith("data:image/jpeg;base64,")) throw new IOException();
            byte[] raw=Base64.getDecoder().decode(input.substring(23));
            var reader=ImageIO.getImageReadersByFormatName("jpeg").next();
            try(var in=new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(raw))){
                reader.setInput(in);
                if(reader.getWidth(0)>256 || reader.getHeight(0)>256) throw new IOException();
                var out=new ByteArrayOutputStream();
                ImageIO.write(reader.read(0),"jpeg",out);
                if(out.size()>74000)throw new IOException();
                return "data:image/jpeg;base64,"+Base64.getEncoder().encodeToString(out.toByteArray());
            } finally {reader.dispose();}
        } catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
    }

    @PutMapping("/profile")
    public Map<String,Object> save(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Details data){
        db.update("""
            INSERT INTO account_preferences(user_id,city,occupation,photo) VALUES (?,?,?,?)
            ON CONFLICT(user_id) DO UPDATE SET city=excluded.city,occupation=excluded.occupation,photo=excluded.photo
            """,active(jwt),data.city().trim(),data.occupation().trim(),photo(data.photo()));
        return profile(jwt);
    }

    @GetMapping("/requests")
    public List<Map<String,Object>> requests(@AuthenticationPrincipal Jwt jwt){
        return db.queryForList("""
          SELECT application_id,offer_id,purpose,installment_number,installment_amount,to_char(due_date,'YYYY-MM-DD') AS due_date,
                 due_date-(now() AT TIME ZONE 'Asia/Kolkata')::date AS days
          FROM demo_payment_requests WHERE borrower_id=? ORDER BY due_date,offer_id
          """,active(jwt));
    }
}
