package app.fincore.mobile;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import java.util.*;
import java.net.URI;

public class Main extends Activity {
  LinearLayout body;
  ScrollView page;
  final int ink=0xff103944,green=0xff00695e;
  int px(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
  void add(View v,int top){
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
    p.topMargin=px(top);body.addView(v,p);
  }
  TextView line(String s,int size,int color){
    TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
    if(size>=19)t.setTypeface(Typeface.DEFAULT_BOLD);add(t,12);return t;
  }
  EditText field(String label,String initial,int input){
    line(label,14,ink);EditText f=new EditText(this);f.setText(initial);f.setInputType(input);
    f.setSingleLine();f.setTextColor(ink);f.setTextSize(18);add(f,2);return f;
  }
  void button(String title,View.OnClickListener click,int color){
    Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextColor(Color.WHITE);
    GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(px(15));
    b.setBackgroundDrawable(bg);b.setOnClickListener(click);add(b,14);
  }
  public void onCreate(Bundle state){super.onCreate(state);home();}
  void reset(){
    page=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(px(22),px(34),px(22),px(48));page.setBackgroundColor(0xfff3f6f7);
    page.addView(body);setContentView(page);line("FinCore",24,green);
  }
  String saved(){return getPreferences(0).getString("origin","");}
  void home(){
    reset();
    line("Welcome",32,ink);
    line("Sign in with your email or verified mobile number. We'll send a code to the contact you choose.",16,ink);
    button("Sign in",v->open("/login"),green);
    button("Create account",v->open("/register"),ink);
    button("Forgot password?",v->open("/recover"),green);
    line("Never share your password or a one-time code.",14,ink);
    line(saved().isEmpty()?"Connect your FinCore server to continue.":"Opens in your browser at "+saved(),14,ink);
    button("Server settings",v->connect(""),ink);
  }
  void open(String path){
    if(saved().isEmpty()){connect(path);return;}
    try{
      startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(saved()+path)).addCategory(Intent.CATEGORY_BROWSABLE));
    }catch(Exception ex){Toast.makeText(this,"Install a web browser to continue.",Toast.LENGTH_LONG).show();}
  }
  void connect(String path){
    reset();line("Connect FinCore",26,ink);
    line("Use only your own trusted HTTPS server. Your password and codes stay in the browser.",15,ink);
    final EditText origin=field("Server address",saved().isEmpty()?"https://":saved(),17);
    button("Continue",v->{
      try{
        URI u=new URI(origin.getText().toString().trim());
        if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!u.getPath().matches("/?")||u.getPort()>65535)throw new Exception();
        select("https://"+u.getRawAuthority(),path);
      }catch(Exception ex){origin.setError("Enter your HTTPS domain without a path");}
    },green);
    line("Developer preview only. Use USB after forwarding port 3000 from your own computer.",14,ink);
    button("Use USB preview",v->select("http://localhost:3000",path),ink);
    button("Back",v->home(),ink);
  }
  void select(String site,String path){
    getPreferences(0).edit().putString("origin",site).apply();
    home();if(!path.isEmpty())open(path);
  }
}
