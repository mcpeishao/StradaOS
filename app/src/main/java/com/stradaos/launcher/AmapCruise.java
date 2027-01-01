package com.stradaos.launcher;
import android.content.*;
import android.net.Uri;
import android.os.*;
/** Auto-start Gaode (Amap) car cruise in background, then return to StradaOS home.
    The cruise process keeps broadcasting traffic-light countdowns
    (AUTONAVI_STANDARD_BROADCAST_SEND) which the home map panel overlays. */
public final class AmapCruise {
    static final String[] PKGS={"com.autonavi.amapauto","com.autonavi.amapautolite","com.autonavi.minimap"};
    private static boolean started;
    private AmapCruise(){}
    static String installedPkg(Context c){for(String p:PKGS){try{c.getPackageManager().getPackageInfo(p,0);return p;}catch(Exception ignored){}}return null;}
    /** Open Gaode cruise full-screen (user tapped the home map). */
    public static boolean openCruise(Context c){
        String p=installedPkg(c); if(p==null) return false;
        // 1) AmapAuto cruise deep-link / standard broadcast protocol
        try{Intent b=new Intent("AUTONAVI_STANDARD_BROADCAST_SEND");b.setPackage(p);b.putExtra("KEY_TYPE",10038);c.sendBroadcast(b);}catch(Exception ignored){}
        String[] uris={"androidamap://cruise?sourceApplication=StradaOS","amapauto://cruise","androidamap://navi?sourceApplication=StradaOS&dev=0&style=2"};
        for(String u:uris){try{Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(u));i.setPackage(p);i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);c.startActivity(i);return true;}catch(Exception ignored){}}
        try{Intent i=c.getPackageManager().getLaunchIntentForPackage(p);if(i!=null){i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);c.startActivity(i);return true;}}catch(Exception ignored){}
        return false;
    }
    /** Once per process: launch cruise, give it time to start, then bring home back to front.
        Result looks like picture-in-picture: home stays visible, cruise runs behind it. */
    public static void startInBackground(final Context ctx){
        if(started) return; started=true;
        final Context c=ctx.getApplicationContext();
        if(installedPkg(c)==null) return;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable(){public void run(){
            if(!openCruise(c)) return;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable(){public void run(){
                try{Intent h=new Intent(c,Main.class);h.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);c.startActivity(h);}catch(Exception ignored){}
            }},3500);
        }},1200);
    }
}
