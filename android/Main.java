package app.fincore.mobile;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.JsonReader;
import android.util.JsonWriter;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import javax.net.ssl.HttpsURLConnection;

public final class Main extends Activity {
 static final String origin="https://fincore-api-gn8z.onrender.com";
 static final String APPS="loan-applications", STAFF="operations/"+APPS;
 static final int ink=0xff102d35, teal=0xff00695d, mint=0xffe1f4ee, muted=0xff49646b, white=0xffffffff;
 static final int PHONE=InputType.TYPE_CLASS_PHONE, PASS=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,
 MAIL=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, NUM=InputType.TYPE_CLASS_NUMBER, AMT=NUM|InputType.TYPE_NUMBER_FLAG_DECIMAL;
 String token="",email="",role="",photo="";
 int version;
 boolean busy;
 Future<?> pending;
 TextView progress;
 Button clicked,waiting;
 String oldLabel;
 void finishRequest(){
   busy=false;pending=null;bar.setVisibility(View.INVISIBLE);progress.setVisibility(View.GONE);
   if(waiting!=null){waiting.setEnabled(true);waiting.setText(oldLabel);waiting=null;}
 }
 void leave(){
   version++;
   if(pending!=null)pending.cancel(true);
   finishRequest();
 }

 Runnable previous;
 LinearLayout root,body;
 ProgressBar bar;
 TextView alert;
 ImageView avatar;
 final ExecutorService io=Executors.newFixedThreadPool(2);
 static class Row extends HashMap<String,String>{
   List<Row> rows=new ArrayList<>();
   String s(String key){String v=get(key);return v==null?"":v;}
   String amount(String key){try{return "₹"+NumberFormat.getNumberInstance(new Locale("en","IN")).format(new BigDecimal(s(key)));}catch(Exception e){return "—";}}
 }
 static Row read(JsonReader r)throws IOException{
   Row row=new Row();
   if(r.peek()==android.util.JsonToken.BEGIN_ARRAY){
     r.beginArray();while(r.hasNext())row.rows.add(read(r));r.endArray();return row;
   }
   r.beginObject();
   while(r.hasNext()){
     String k=r.nextName();
     switch(r.peek()){
       case BEGIN_ARRAY: if(k.equals("content")||k.equals("installments"))row.rows=read(r).rows;else r.skipValue();break;
       case STRING:case NUMBER:row.put(k,r.nextString());break;
       case BOOLEAN:row.put(k,String.valueOf(r.nextBoolean()));break;
       default:r.skipValue();
     }
   }
   r.endObject();return row;
 }
 static String json(String... items){
   try{StringWriter s=new StringWriter();JsonWriter w=new JsonWriter(s);w.beginObject();
    for(int i=0;i<items.length;i+=2)if(items[i+1]!=null)w.name(items[i]).value(items[i+1]);
    w.endObject();w.close();return s.toString();
   }catch(IOException e){throw new IllegalStateException(e);}
 }
 static class Failure extends IOException{int code;Failure(int c){code=c;}}
 static HttpsURLConnection connect(String url)throws IOException{
   if(!origin.startsWith("https://")||!url.startsWith(origin+"/api/"))throw new IOException("Invalid API origin");
   HttpsURLConnection h=(HttpsURLConnection)new URL(url).openConnection();
   h.setConnectTimeout(10000);h.setReadTimeout(24000);h.setInstanceFollowRedirects(false);h.setUseCaches(false);return h;
 }
 Row call(String method,String path,String data)throws IOException{
   HttpsURLConnection h=connect(origin+"/api/"+path);
   try{
    h.setRequestMethod(method);
    if(!token.isEmpty())h.setRequestProperty("Authorization","Bearer "+token);
    h.setRequestProperty("Accept","application/json");
    if(data!=null){
     h.setRequestProperty("Content-Type","application/json");h.setDoOutput(true);
     try(OutputStream o=h.getOutputStream()){o.write(data.getBytes("UTF-8"));}
    }
    int code=h.getResponseCode();
    if(code<200||code>=300)throw new Failure(code);
    if(path.equals("health")&&h.getContentType()!=null&&h.getContentType().contains("text/html"))throw new Failure(503);
    if(code==204||h.getContentLength()==0)return new Row();
    try(JsonReader r=new JsonReader(new InputStreamReader(h.getInputStream(),"UTF-8"))){return read(r);}
   }finally{h.disconnect();}
 }
 interface Work{Row run()throws Exception;}
 interface Done{void show(Row data);}
 void run(Work work,Done done){run(work,done,"Working…",false);}
 void run(Work work,Done done,String message,boolean checking){
   if(busy)return;
   busy=true;int current=version;bar.setVisibility(View.VISIBLE);alert.setVisibility(View.GONE);
   progress.setText(message);progress.setVisibility(View.VISIBLE);
   if(clicked!=null){waiting=clicked;oldLabel=waiting.getText().toString();waiting.setEnabled(false);waiting.setText("Please wait…");}
   pending=io.submit(()->{
    try{Row result=work.run();runOnUiThread(()->{
     if(current!=version)return;
     finishRequest();done.show(result);
    });}catch(Exception e){
     int code=e instanceof Failure?((Failure)e).code:0;
     runOnUiThread(()->{
      if(current!=version)return;
      finishRequest();
      if(e instanceof javax.net.ssl.SSLException){error("Secure connection failed. Check the phone date and network.");return;}
      if(e instanceof UnknownHostException){error("Cannot reach FinCore. Check mobile data or Wi-Fi.");return;}
      if(checking&&(code==404||code==426)){error("The server needs an update. No details were sent.");return;}
      if(checking){error("FinCore isn’t ready yet. No details sent. Try again in a minute.");return;}
      if(e instanceof SocketTimeoutException){error("Request timed out. Check for a code or refresh your records before retrying.");return;}
      if(code==503&&message.startsWith("Requesting your SMS")){error("SMS could not be sent. Check the number. Trial delivery may be restricted.");return;}
      if(code==503&&message.startsWith("Sending email")){error("Email delivery is unavailable. Please try again later.");return;}
      if(code==401&&!token.isEmpty()){logout();error("Session expired. Sign in again.");return;}
      error(code==401?"Check your email or mobile and password.":code==400?"Check the information or verification code and try again.":code==403?"This number or account does not have access to this pilot.":code==404?"Record unavailable. Check your profile.":code==409?"This record already exists or changed. Refresh before trying again.":code==410?"Code expired or used. Start again.":code==423?"The pilot is full. Existing members can still sign in.":code==429?"Too many attempts. Wait before trying again.":code==503?"Service unavailable. If requesting a code, delivery may be offline.":"Request unconfirmed"+(code>0?" (HTTP "+code+")":"")+". Check your records before retrying.");
     });
    }
   });
 }
 void get(String p,Done d){run(()->call("GET",p,null),d);}
 void post(String p,String data,Done d){run(()->call("POST",p,data),d);}
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 GradientDrawable bg(int color,int radius){
   GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
 }
 void add(View v,int gap){
   LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(-1,-2);l.topMargin=dp(gap);body.addView(v,l);
 }
 TextView text(String s,int size,int color,boolean bold){
   TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
   t.setLineSpacing(dp(2),1);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
   add(t,10);return t;
 }
 void note(String s){text(s,15,muted,false);}
 void section(String s){text(s,19,ink,true).setPadding(0,dp(12),0,0);}
 void panel(String s){TextView t=text(s,17,ink,true);t.setBackground(bg(mint,16));t.setPadding(dp(17),dp(16),dp(17),dp(16));}
 Button button(String title,boolean primary,Runnable go){
   Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(16);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
   b.setTextColor(primary?white:teal);b.setBackground(bg(primary?teal:white,14));b.setMinHeight(dp(52));
   b.setPadding(dp(16),dp(12),dp(16),dp(12));b.setOnClickListener(v->{if(!busy){clicked=b;try{go.run();}finally{clicked=null;}}else progress.announceForAccessibility(progress.getText());});add(b,12);return b;
 }
 void action(String s,Runnable r){button(s,true,r);}
 void link(String s,Runnable r){button(s,false,r);}
 EditText field(String name,int type,String initial){
   text(name,14,ink,true);EditText e=new EditText(this);e.setTextColor(ink);e.setTextSize(17);
   e.setSingleLine(true);e.setInputType(type);e.setSaveEnabled(false);e.setContentDescription(name);e.setText(initial);
   GradientDrawable box=bg(white,12);box.setStroke(dp(1),0xffbfd2ce);e.setBackground(box);
   e.setPadding(dp(14),dp(12),dp(14),dp(12));e.setMinHeight(dp(52));add(e,5);return e;
 }
 String val(EditText e){return e.getText().toString().trim();}
 void error(String s){alert.setText(s);alert.setVisibility(View.VISIBLE);alert.announceForAccessibility(s);}
 void page(String title,Runnable back){
   version++;previous=back;root.removeAllViews();
   body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(22),dp(14),dp(22),dp(32));
   ScrollView sc=new ScrollView(this);sc.addView(body);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
   TextView top=text(back==null?"FinCore   /   DEMO":"‹   Back      /      FinCore",16,teal,true);
   top.setMinHeight(dp(46));top.setGravity(Gravity.CENTER_VERTICAL);if(back!=null)top.setOnClickListener(v->onBackPressed());
   text(title,30,ink,true);
   bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setIndeterminate(true);
   bar.setVisibility(View.INVISIBLE);root.addView(bar,new LinearLayout.LayoutParams(-1,dp(4)));
   progress=new TextView(this);progress.setTextColor(teal);progress.setTextSize(15);
   progress.setPadding(dp(20),dp(12),dp(20),dp(12));progress.setVisibility(View.GONE);root.addView(progress);
   alert=new TextView(this);alert.setTextColor(0xff952332);alert.setTextSize(15);alert.setBackgroundColor(0xffffeeeb);
   alert.setPadding(dp(20),dp(12),dp(20),dp(12));alert.setVisibility(View.GONE);root.addView(alert);
 }
 void confirm(String question,Runnable ok){
  new AlertDialog.Builder(this).setTitle("Confirm action").setMessage(question)
    .setNegativeButton("Back",null).setPositiveButton("Confirm",(d,i)->ok.run()).show();
 }
 @Override public void onBackPressed(){if(busy)leave();if(previous!=null)previous.run();else if(!token.isEmpty())logout();else finish();}
 @Override protected void onDestroy(){version++;io.shutdownNow();super.onDestroy();}
 @Override public void onCreate(Bundle state){
   super.onCreate(state);
   getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xfff4f8f7);
   root.setFitsSystemWindows(true);setContentView(root);login();
 }
 void logout(){token="";email="";role="";photo="";avatar=null;login();}
 void discover(Runnable go){discover(false,go);}
 void discover(boolean signup,Runnable go){
   Button source=clicked;
   run(()->{
     // Retry read-only readiness checks only.
     for(int i=0;i<7;i++){
       if(Thread.currentThread().isInterrupted())throw new InterruptedException();
       try{
         Row health=call("GET","health",null);
         if("UP".equals(health.s("status"))&&"FinCore API".equals(health.s("application"))){
           Row config=call("GET","v1/auth/bootstrap",null);
           if(!"1".equals(config.s("contract"))||!"SIMULATED_ONLY".equals(config.s("moneyMovement")))throw new Failure(426);
           return config;
         }
       }catch(Failure f){if(f.code!=502&&f.code!=503&&f.code!=504)throw f;}
        catch(SocketTimeoutException ignored){}
        catch(android.util.MalformedJsonException ignored){}
       if(i<6)Thread.sleep(3000);
     }
     throw new IOException();
   },health->{
     if(signup&&!"true".equals(health.s("emailConfigured"))){
       error("Registration is paused while email verification is set up. No SMS requested.");return;
     }
     if(signup&&!"true".equals(health.s("smsConfigured"))){
       error("Registration is paused while mobile verification is set up. No SMS requested.");return;
     }
     clicked=source;
     try{go.run();}finally{clicked=null;}
   },"Connecting to FinCore… Startup can take a few minutes. You can go back.",true);
 }
 void login(){
   page("Welcome back",null);
   note("Use your registered email or verified mobile. We’ll send a code after checking your password.");
   EditText id=field("Email or mobile number",1,""),pw=field("Password",PASS,"");
   action("Sign in",()->{
     if(val(id).isEmpty()||pw.length()==0){error("Enter both details.");return;}
     String contact=val(id),data=json("action","login","identifier",contact,"password",pw.getText().toString());
     discover(()->flow(data,contact));
   });
   link("Create account",()->mobile(false));link("Forgot password?",this::reset);
   note("Borrower pilot   ·   Simulated credit only\nNo real loans or payments.");
 }
 void mobile(boolean link){
   page(link?"Add mobile sign-in":"Your mobile number",link?this::profile:this::login);
   note("Enter your mobile number to receive an OTP.");
   EditText number=field("Mobile number   +91",PHONE,"");
   action("Send SMS code",()->{
    String contact=val(number).replaceAll("[ ()-]","").replaceFirst("^[+]91","");
    if(!contact.matches("[6-9][0-9]{9}")){error("Enter a valid 10-digit mobile number.");return;}

    discover(!link,()->run(()->call("POST","v1/auth/flow",json("action",link?"link":"signup","identifier",contact)),
      r->showFlow(r,contact),"Requesting your SMS code…",false));
   });
 }
 void flow(String data,String contact){
   post("v1/auth/flow",data,r->showFlow(r,contact));
 }
 void showFlow(Row r,String contact){
    String id=r.s("flow"),stage=r.s("stage");
    if(!r.s("accessToken").isEmpty()){
      token=r.s("accessToken");role=r.s("role");email=r.s("email");if(staff())home();else startBorrower();return;
    }
    switch(stage){
     case "address":{
      page("Your email address",this::login);note("Mobile verified. Verify your email for sign-in and recovery.");
      EditText mail=field("Email address",MAIL,"");
      action("Send email code",()->{
       String destination=val(mail);
       if(!android.util.Patterns.EMAIL_ADDRESS.matcher(destination).matches()){error("Enter a valid email address.");return;}
       run(()->call("POST","v1/auth/flow",json("action","email","flow",id,"email",destination)),
          next->showFlow(next,destination),"Sending email code…",false);
      });break;
     }
     case "password":password(id,null);break;
     case "created":login();panel("Account created. Sign in to continue.");break;
     case "linked":profile();break;
     case "phone":case "email":case "link":case "login":{
      page("Enter your code",token.isEmpty()?this::login:this::profile);
      note("Check "+r.s("channel")+" for "+contact+". The code expires in five minutes.");
      EditText code=field("Six-digit code",NUM,"");
      code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
      code.requestFocus();
      code.post(()->{if(code.hasFocus())((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(code,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);});
      action("Verify code",()->{
       if(!val(code).matches("[0-9]{6}")){error("Enter all six digits.");return;}
       String digits=val(code);code.setText("");
       flow(json("action","verify","flow",id,"code",digits),contact);
      });
      Button resend=button("Resend in 60 seconds",false,()->flow(json("action","resend","flow",id),contact));
      resend.setEnabled(false);int current=version;
      resend.postDelayed(()->{if(version==current){resend.setText("Send a new code");resend.setEnabled(true);}},60000);
      break;
     }
     default:error("Unknown response. Update FinCore.");
    }
 }
 void reset(){
   page("Recover access",this::login);note("Borrower accounts can reset a password by email.");
   EditText mail=field("Registered email",MAIL,"");
   action("Request recovery code",()->discover(()->{
     String address=val(mail);
     post("auth/code",json("email",address,"purpose","reset"),r->password(null,address));
   }));
 }
 void password(String flowId,String address){
   page("Create a password",this::login);
   if(address==null)panel("Mobile and email verified. Next, set your password and finish your profile.");
   if(address!=null)note("If your account is eligible, check your email for a recovery code.");
   EditText code=address==null?null:field("Eight-digit recovery code",NUM,"");
   EditText pw=field("Password  ·  10–72 characters",PASS,""),again=field("Confirm password",PASS,"");
   action(address==null?"Create account":"Save password",()->{
    String p=pw.getText().toString();
    if(p.trim().isEmpty()||p.length()<10||p.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72||!p.equals(again.getText().toString())){
      error("Match both passwords. Use 10 characters or more and at most 72 bytes.");return;
    }
    if(address==null)flow(json("action","createSession","flow",flowId,"password",p),"");
    else post("auth/reset",json("email",address,"code",val(code),"password",p),r->{login();panel("Password changed. Sign in again.");});
   });
 }
 boolean staff(){return role.equals("ADMIN")||role.equals("OPERATIONS");}
 void home(){
   page(staff()?"Review desk":"Your account",null);
   note(email+"   ·   "+role);panel("Pilot account\nNo real funds are transferred.");
   if(staff()){
    for(String status:new String[]{"SUBMITTED","UNDER_REVIEW","APPROVED","REJECTED"})
      link(status.replace('_',' '),()->queue(status,0));
   }else{
    action("Apply for a loan",()->apply(new Row()));
    link("My applications & offers",this::applications);
    link("My loans",this::loans);
    link("Upcoming installments",this::requests);
    link("Personal profile",this::profile);
   }
   if(!staff())link("Account security",this::security);
   link("Sign out",this::logout);
 }
 void startBorrower(){
   page("Setting up your account",this::logout);
   link("Try again",this::startBorrower);
   get("account/profile",p->{if("true".equals(p.s("complete")))home();else editProfile(p);});
 }
 void security(){
   page("Account security",this::home);
   note("Sign in with your password and the code sent to the email or mobile you enter.");
   note("For password recovery, sign out and choose Forgot password.");
   action("Sign out on all devices",()->confirm("End every active session, including this one?",
     ()->post("account/end-sessions","{}",r->{logout();panel("All devices signed out.");})));
 }
 void profile(){
   page("Personal profile",this::home);link("Refresh",this::profile);
   get("account/profile",this::editProfile);
 }
 void editProfile(Row p){
    boolean complete="true".equals(p.s("complete"));
    page(complete?"Personal profile":"Finish your profile",complete?this::home:this::logout);
    if(!"true".equals(p.s("verified"))){note("Sign in with your email address to verify it.");link("Sign out",this::logout);return;}
    note("Verified email   ·   "+p.s("email"));
    if(p.s("mobile").isEmpty()){action("Verify mobile",()->mobile(true));return;}
    note("Verified mobile   ·   "+p.s("mobile"));
    if(!complete)panel("Both contacts verified. Add your details to finish setup.");
    note("This pilot simulates loans. Use sample details. Never enter bank or ID numbers.");
    avatar=new ImageView(this);avatar.setContentDescription("Profile picture");avatar.setAdjustViewBounds(true);avatar.setMaxHeight(dp(105));add(avatar,10);
    photo=p.s("photo");
    if(photo.startsWith("data:image/jpeg;base64,")){byte[] bytes=Base64.decode(photo.substring(23),Base64.DEFAULT);avatar.setImageBitmap(BitmapFactory.decodeByteArray(bytes,0,bytes.length));}
    link("Choose photo",()->startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),12));
    link("Remove photo",()->{photo="";avatar.setImageDrawable(null);});
    EditText name=field("Full name",1,p.s("name")),city=field("City",1,p.s("city")),job=field("Occupation",1,p.s("occupation"));
    note("Your photo is optional. Saving uses your verified mobile as your contact number.");
    action(complete?"Save profile":"Save and continue",()->{
     if(val(name).isEmpty()||val(name).length()>100||val(city).isEmpty()||val(city).length()>80||val(job).isEmpty()||val(job).length()>60){
       error("Enter your name, city and occupation.");return;
     }
     String details=json("name",val(name),"city",val(city),"occupation",val(job),"photo",photo);
     run(()->call("PUT","account/personal",details),x->{home();panel("Profile saved");});
    });
 }
 @Override protected void onActivityResult(int req,int result,Intent data){
   super.onActivityResult(req,result,data);
   if(req!=12||result!=RESULT_OK||data==null||data.getData()==null||avatar==null)return;
   try{
    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
    try(InputStream in=getContentResolver().openInputStream(data.getData())){BitmapFactory.decodeStream(in,null,opts);}
    if(opts.outWidth<=0||opts.outHeight<=0)throw new IOException();
    opts.inJustDecodeBounds=false;opts.inSampleSize=1;
    while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>512)opts.inSampleSize*=2;
    Bitmap b;try(InputStream in=getContentResolver().openInputStream(data.getData())){b=BitmapFactory.decodeStream(in,null,opts);}
    int n=Math.min(b.getWidth(),b.getHeight());
    b=Bitmap.createScaledBitmap(Bitmap.createBitmap(b,(b.getWidth()-n)/2,(b.getHeight()-n)/2,n,n),192,192,true);
    ByteArrayOutputStream out=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.JPEG,82,out);
    photo="data:image/jpeg;base64,"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);avatar.setImageBitmap(b);
   }catch(Exception e){error("Choose a readable photo.");}
 }

 void apply(Row a){
   page(a.isEmpty()?"New application":"Edit draft",this::home);
   note("Complete your profile first. Saving creates a draft for you to review.");
   EditText amount=field("Amount   ₹",AMT,a.s("requestedAmount")),months=field("Months   ·   1–120",NUM,a.s("requestedTenureMonths")),purpose=field("Purpose",1,a.s("purpose"));
   action("Save draft",()->{
    if(!val(amount).matches("[0-9]{1,13}(\\.[0-9]{1,2})?")||new BigDecimal(val(amount)).signum()<=0||!val(months).matches("[1-9][0-9]{0,2}")||Integer.parseInt(val(months))>120||val(purpose).isEmpty()){error("Check amount, duration and purpose.");return;}
    String data=json("requestedAmount",val(amount),"requestedTenureMonths",val(months),"purpose",val(purpose));
    run(()->call(a.isEmpty()?"POST":"PATCH",a.isEmpty()?APPS:APPS+"/"+a.s("id"),data),r->detail(r.s("id")));
   });
   link("Personal profile",this::profile);
 }
 String summary(Row a){return a.amount("requestedAmount")+"   ·   "+a.s("requestedTenureMonths")+" months\n"+a.s("purpose")+"   /   "+a.s("status").replace('_',' ');}
 void applications(){
   page("Applications",this::home);action("New application",()->apply(new Row()));link("Refresh",this::applications);
   get(APPS,a->list(a.rows));
 }
 void list(List<Row> rows){
   if(rows.isEmpty())note("No applications here yet.");
   for(Row r:rows)link(summary(r),()->detail(r.s("id")));
 }
 void queue(String status,int n){
   page(status.replace('_',' '),this::home);
   link("Refresh",()->queue(status,n));
   get(STAFF+"?status="+status+"&page="+n+"&size=20",q->{
    note(q.s("totalElements")+" applications   ·   Page "+(n+1));
    list(q.rows);
    if(n>0)link("Previous",()->queue(status,n-1));
    if(q.rows.size()==20&&!"true".equals(q.s("last")))link("Next",()->queue(status,n+1));
   });
 }
 void change(String label,String path,String data,Runnable next){
   confirm(label,()->post(path,data,r->next.run()));
 }
 void detail(String id){
   page("Application",staff()?this::home:this::applications);
   String p=(staff()?STAFF:APPS)+"/"+id;
   Runnable refresh=()->detail(id);
   link("Refresh record",refresh);
   get(p,a->{
    panel(summary(a));note("Reference   "+id);
    switch(a.s("status")){
     case "DRAFT":
      if(!staff()){
       action("Submit",()->change("Submit for review?",p+"/submit",null,refresh));
       link("Edit draft",()->apply(a));
       link("Cancel application",()->change("Cancel this application?",p+"/cancel",null,refresh));
      }break;
     case "SUBMITTED":
      if(staff())action("Start review",()->change("Begin review?",p+"/start-review",null,refresh));
      else link("Cancel application",()->change("Cancel this application?",p+"/cancel",null,refresh));break;
     case "UNDER_REVIEW":
      if(staff()){
       EditText why=field("Decision reason",1,"");
       for(String d:new String[]{"APPROVED","REJECTED"})link(d.equals("APPROVED")?"Approve":"Reject",()->{
        if(val(why).isEmpty()){error("Give a decision reason.");return;}
        change("Set final decision to "+d+"?",p+"/decision",json("decision",d,"reason",val(why)),refresh);
       });
      }break;
     case "APPROVED":
      section("Offer versions");
      if(staff())action("Prepare offer",()->draft(a));
      get(p+"/offers",o->{
       if(o.rows.isEmpty())note("No offers available.");
       for(Row item:o.rows)link("V"+item.s("version")+"    "+item.amount("principalAmount")+"   ·   "+item.s("status"),()->offer(item));
      });break;
    }
   });
 }
 void draft(Row a){
   String id=a.s("id");
   page("Offer terms",()->detail(id));
   EditText cash=field("Principal   ₹",AMT,a.s("requestedAmount")),rate=field("Annual interest   %",AMT,""),months=field("Months",NUM,a.s("requestedTenureMonths"));
   action("Create draft",()->{
    if(val(cash).isEmpty()||val(rate).isEmpty()||val(months).isEmpty()){error("Complete all fields.");return;}
    change("Save these terms as a draft?",STAFF+"/"+id+"/offers",json("principalAmount",val(cash),"annualInterestRate",val(rate),"tenureMonths",val(months)),()->detail(id));
   });
 }
 void offer(Row o){
   String id=o.s("id"),aid=o.s("applicationId"),status=o.s("status"),path="loan-offers/"+id;
   Runnable back=()->detail(aid);
   page("Offer   /   V"+o.s("version"),back);
   panel(o.amount("principalAmount")+"   ·   "+o.s("annualInterestRate")+"% p.a.\n"+o.s("tenureMonths")+" months   ·   "+status);
   note("Interest   "+o.amount("totalInterest")+"\nTotal repayment   "+o.amount("totalRepayment"));
   if(!o.s("expiresAt").isEmpty())note("Valid until   "+o.s("expiresAt"));
   if("ACCEPTED".equals(status))action("Repayment history",()->servicing(aid,id));
   if(staff()){
    if(status.equals("DRAFT"))action("Issue offer",()->change("Issue these terms?", "operations/"+path+"/issue",null,back));
    if(status.equals("DRAFT")||status.equals("ISSUED"))link("Withdraw offer",()->change("Withdraw this offer?","operations/"+path+"/withdraw",null,back));
   }else{
    get(path+"/schedule",r->{
     if("ISSUED".equals(status))action("Accept offer",()->change("Accept this simulated loan with total repayment "+o.amount("totalRepayment")+"?",path+"/accept",null,back));
     section("Repayment schedule");
     for(Row i:r.rows)note("#"+i.s("installmentNumber")+"    "+i.amount("installmentAmount")+"   ·   Interest "+i.amount("interestAmount"));
    });
   }
 }
 void loans(){
   page("My loans",this::home);link("Refresh",this::loans);
   get(APPS,r->{
    boolean found=false;
    for(Row a:r.rows)if(a.s("status").equals("APPROVED")){
     found=true;link(a.s("purpose")+"   ·   "+a.amount("requestedAmount"),()->detail(a.s("id")));
    }
    if(!found)note("No approved applications yet.");else note("Choose an approved application, then an accepted offer to view repayments.");
   });
 }
 void requests(){
   page("Upcoming installments",this::home);
   note("Simulated reminders. No money will be collected.");
   get("account/requests",q->{
    if(q.rows.isEmpty())panel("Nothing due");
    for(Row r:q.rows)link(r.amount("installment_amount")+"   ·   "+r.s("due_date")+"\n"+r.s("purpose"),()->servicing(r.s("application_id"),r.s("offer_id")));
   });
 }
 void servicing(String aid,String id){
   page("Repayment history",()->detail(aid));
   String p=(staff()?STAFF+"/"+aid+"/offers/":"loan-offers/")+id+"/demo-servicing";
   Runnable refresh=()->servicing(aid,id);link("Refresh",refresh);
   get(p,r->{
    panel(r.s("status").replace('_',' ')+"\nRemaining   "+r.amount("remainingDemoRepayment"));
    note("Recorded   "+r.amount("recordedPayments")+"\nSimulated ledger only.");
    if(staff()&&r.s("status").equals("AWAITING_DEMO_DISBURSEMENT"))action("Record demo disbursement",()->change("Record simulated disbursement?",p+"/disburse",null,refresh));
    boolean next=staff()&&r.s("status").equals("DEMO_ACTIVE");
    for(Row i:r.rows){
     boolean paid=!i.s("demoPaymentRecordedAt").isEmpty();String n=i.s("installmentNumber");
     section("#"+n+"    "+i.amount("amount")+"   ·   "+(paid?"Recorded":"Pending"));
     note("Principal "+i.amount("principal")+"    Interest "+i.amount("interest"));
     if(next&&!paid){next=false;action("Record installment "+n,()->change("Record simulated installment "+n+"?",p+"/installments/"+n,null,refresh));}
    }
   });
 }
}
