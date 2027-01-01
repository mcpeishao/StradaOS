package com.stradaos.launcher;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.location.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
/** Picture-in-picture style Gaode map embedded directly in the home screen:
    Amap tiles + GPS position, traffic-light countdown overlay fed by the
    background Amap cruise broadcast, tap to open Gaode cruise full-screen.
    No icon tap and no floating window needed; shown automatically on boot/home. */
public class HomeAmapPanel extends FrameLayout implements LocationListener {
    private final AmapFloat.MapView map;
    private final TextView light, badge;
    private LocationManager lm;
    private BroadcastReceiver rx;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private int status=-1, countdown=-1; private long lastLight;
    private final Runnable tick=new Runnable(){public void run(){
        if(countdown>0 && System.currentTimeMillis()-lastLight>900){countdown--;lastLight=System.currentTimeMillis();showLight();}
        if(System.currentTimeMillis()-lastLight>8000 && light.getVisibility()==VISIBLE) light.setVisibility(GONE);
        ui.postDelayed(this,500);}};
    public HomeAmapPanel(final Context c){
        super(c);
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xFF101820);bg.setCornerRadius(28f);
        bg.setStroke(2,0xFF2E86FF);setBackground(bg);if(Build.VERSION.SDK_INT>=21)setClipToOutline(true);
        try{setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),28f);}});}catch(Exception ignored){}
        map=new AmapFloat.MapView(c);addView(map,new LayoutParams(-1,-1));
        badge=new TextView(c);badge.setText("高德地图 · 巡航中");badge.setTextColor(Color.WHITE);badge.setTextSize(13);
        badge.setPadding(18,8,18,8);GradientDrawable bb=new GradientDrawable();bb.setColor(0xCC0B6BFF);bb.setCornerRadius(20f);badge.setBackground(bb);
        LayoutParams bp=new LayoutParams(-2,-2);bp.gravity=Gravity.TOP|Gravity.START;bp.setMargins(14,12,0,0);addView(badge,bp);
        light=new TextView(c);light.setTextSize(30);light.setTypeface(Typeface.DEFAULT_BOLD);light.setPadding(26,12,26,12);
        GradientDrawable lb=new GradientDrawable();lb.setColor(0xDD000000);lb.setCornerRadius(24f);light.setBackground(lb);light.setVisibility(GONE);
        LayoutParams lp=new LayoutParams(-2,-2);lp.gravity=Gravity.TOP|Gravity.END;lp.setMargins(0,12,14,0);addView(light,lp);
        TextView hint=new TextView(c);hint.setText("点按打开高德巡航");hint.setTextColor(0xFFDDE8F5);hint.setTextSize(12);
        hint.setPadding(16,6,16,6);GradientDrawable hb=new GradientDrawable();hb.setColor(0xAA000000);hb.setCornerRadius(16f);hint.setBackground(hb);
        LayoutParams hp=new LayoutParams(-2,-2);hp.gravity=Gravity.BOTTOM|Gravity.END;hp.setMargins(0,0,14,12);addView(hint,hp);
        setOnClickListener(new OnClickListener(){public void onClick(View v){if(!AmapCruise.openCruise(c))Toast.makeText(c,"未检测到高德地图/车机版",Toast.LENGTH_SHORT).show();}});
        // entrance animation (existing home animations are untouched)
        setAlpha(0f);setScaleX(0.96f);setScaleY(0.96f);setTranslationY(24f);
        animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setStartDelay(160).setDuration(520).start();
    }
    private void showLight(){
        String name;int color;
        if(status==1){name="红灯";color=0xFFFF5252;}else if(status==4){name="绿灯";color=0xFF69F0AE;}else{name="黄灯";color=0xFFFFD740;}
        light.setTextColor(color);light.setText("● "+name+(countdown>=0?" "+countdown+" 秒":""));light.setVisibility(VISIBLE);
    }
    private void parseLight(Bundle b){
        if(b==null)return;int st=b.getInt("trafficLightStatus",-1);int cd=b.getInt("redLightCountDownSeconds",-1);
        if(cd<0)cd=b.getInt("greenLightLastSecond",-1);
        String json=b.getString("lightsData");
        if(json!=null)try{JSONArray a=new JSONArray(json);if(a.length()>0){JSONObject o=a.getJSONObject(0);
            st=o.optInt("trafficLightStatus",st);cd=o.optInt("redLightCountDownSeconds",cd);
            if(cd<0)cd=o.optInt("greenLightLastSecond",-1);if(cd<0)cd=o.optInt("countDownSeconds",o.optInt("countdown",cd));}}catch(Exception ignored){}
        if(st>=0||cd>=0){status=st;countdown=cd;lastLight=System.currentTimeMillis();showLight();}
    }
    protected void onAttachedToWindow(){super.onAttachedToWindow();
        AmapCruise.startInBackground(getContext());
        badge.setText(AmapCruise.installedPkg(getContext())!=null?"高德地图 · 自动巡航":"高德地图");
        try{lm=(LocationManager)getContext().getSystemService(Context.LOCATION_SERVICE);
            Location l=null;try{l=lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);}catch(Exception ignored){}
            if(l==null)try{l=lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);}catch(Exception ignored){}
            if(l!=null)map.setPos(l.getLatitude(),l.getLongitude());
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000,2,this);
            try{lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,2000,5,this);}catch(Exception ignored){}
        }catch(Exception ignored){}
        rx=new BroadcastReceiver(){public void onReceive(Context c,Intent i){parseLight(i.getExtras());}};
        IntentFilter f=new IntentFilter();f.addAction("AUTONAVI_STANDARD_BROADCAST_SEND");f.addAction("com.autonavi.amapauto.AUTONAVI_STANDARD_BROADCAST_SEND");
        try{if(Build.VERSION.SDK_INT>=33)getContext().registerReceiver(rx,f,Context.RECEIVER_EXPORTED);else getContext().registerReceiver(rx,f);}catch(Exception ignored){}
        ui.post(tick);
    }
    protected void onDetachedFromWindow(){
        ui.removeCallbacks(tick);
        if(lm!=null)try{lm.removeUpdates(this);}catch(Exception ignored){}
        if(rx!=null)try{getContext().unregisterReceiver(rx);}catch(Exception ignored){}
        try{map.shutdown();}catch(Exception ignored){}
        super.onDetachedFromWindow();
    }
    public void onLocationChanged(Location l){if(l!=null)map.setPos(l.getLatitude(),l.getLongitude());}
    public void onStatusChanged(String p,int s,Bundle b){}
    public void onProviderEnabled(String p){}
    public void onProviderDisabled(String p){}
}
