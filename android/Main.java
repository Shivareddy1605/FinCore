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
  void home(){
    reset();line("Plan your loan",31,ink);
    line("Offline estimate in rupees. No fees or transfers.",15,ink);
    final EditText amount=field("Loan amount (₹)","20000",8194);
    final EditText rate=field("Annual rate (%)","10.5",8194);
    final EditText months=field("Months","12",InputType.TYPE_CLASS_NUMBER);
    button("Calculate installment",v->{
      try{
        double a=Double.parseDouble(amount.getText().toString()),r=Double.parseDouble(rate.getText().toString());
        int n=Integer.parseInt(months.getText().toString());
        if(!(a>=1&&a<=1e10&&r>=0&&r<=100&&n>=1&&n<=120))throw new IllegalArgumentException();
        schedule(a,r/1200,n);
      }catch(Exception e){Toast.makeText(this,"Check the amount, 0–100% rate and 1–120 months.",Toast.LENGTH_LONG).show();}
    },green);
    button("Open my FinCore account",v->connect(),ink);
    line("Your lender workspace opens in your browser. Check the address before signing in.",13,ink);
  }
  String rs(double n){return String.format(Locale.US,"₹%,.2f",n);}
  void schedule(double a,double r,int n){
    reset();double emi=r==0?a/n:a*r/-Math.expm1(-n*Math.log1p(r));
    line("Monthly estimate",15,ink);line(rs(emi),32,green);
    line("Total "+rs(emi*n)+"  •  Interest "+rs(emi*n-a),16,ink);
    button("Change numbers",v->home(),green);
    button("Open workspace",v->connect(),ink);
    line("Installment breakdown",21,ink);
    for(int i=1;i<=n;i++){
      double interest=a*r,principal=emi-interest;a=Math.max(0,a-principal);
      line("Month "+i+"   ·   Balance "+rs(a),16,green);
      line("Principal "+rs(principal)+"   Interest "+rs(interest),13,ink);
    }
  }
  void connect(){
    reset();line("Connect workspace",28,ink);
    line("Use only the HTTPS origin of your own deployment. Check the domain before entering any details.",15,ink);
    final EditText origin=field("Site address",getPreferences(0).getString("origin","https://"),17);
    button("Continue in browser",v->{
      try{
        URI u=new URI(origin.getText().toString().trim());
        if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!u.getPath().matches("/?"))throw new IllegalArgumentException();
        String site="https://"+u.getRawAuthority();
        startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(site+"/login")).addCategory(Intent.CATEGORY_BROWSABLE));
        getPreferences(0).edit().putString("origin",site).apply();
      }catch(Exception ex){origin.setError("Use https:// followed by your domain only");}
    },green);
    button("Back to planner",v->home(),ink);
  }
}
