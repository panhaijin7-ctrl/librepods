// SPDX-License-Identifier: GPL-3.0-or-later
// LibrePods Guard local additions, 2026-12-30.
package me.kavishdevar.librepods.guard;

import android.app.KeyguardManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.*;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import static me.kavishdevar.librepods.guard.Art.dp;

/** A white battery sheet and a separate text-only status. Never put both on screen. */
final class Bubble {
    private final Guard g;
    private final WindowManager wm;
    private FrameLayout host;
    private Art.Pods card;
    private boolean demoNotice;
    private final Runnable exit=this::close;
    private final PathInterpolator ease=new PathInterpolator(.20f,.82f,.25f,1f);
    Bubble(Guard guard){g=guard;wm=g.app.getSystemService(WindowManager.class);}
    private boolean available(){
        return Settings.canDrawOverlays(g.app)
            && !g.app.getSystemService(KeyguardManager.class).isKeyguardLocked()
            && g.app.getSystemService(PowerManager.class).isInteractive();
    }
    private int widthLimit(){
        Rect rect=wm.getCurrentWindowMetrics().getBounds();
        return Math.min(dp(g.app,364),Math.min(rect.width()-dp(g.app,32),Math.round((rect.height()-dp(g.app,82))*1.48f)));
    }
    boolean open(Logic.Battery data){
        if(!available()||host!=null&&card==null)return false;
        close();
        try{
            int w=widthLimit();if(w<dp(g.app,215))return false;
            card=new Art.Pods(g.app);card.update(data);
            return display(card,w,Math.round(w*Art.Pods.HEIGHT/Art.Pods.WIDTH),true);
        }catch(RuntimeException e){close();return false;}
    }
    boolean notice(String message,boolean demo){
        if(message==null||!available())return false;
        close();
        demoNotice=demo;
        try{
            TextView line=new TextView(g.app);
            line.setText(message);line.setTextColor(0xff19191c);line.setTextSize(TypedValue.COMPLEX_UNIT_SP,15);
            line.setIncludeFontPadding(false);line.setGravity(Gravity.CENTER);
            line.setMinHeight(dp(g.app,42));line.setMaxWidth(Math.max(dp(g.app,208),widthLimit()));
            line.setMaxLines(1);line.setAutoSizeTextTypeUniformWithConfiguration(11,15,1,TypedValue.COMPLEX_UNIT_SP);
            line.setPadding(dp(g.app,21),dp(g.app,11),dp(g.app,21),dp(g.app,11));
            return display(line,WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,false);
        }catch(RuntimeException e){close();return false;}
    }
    private boolean display(View content,int w,int h,boolean battery){
        int pad=dp(g.app,14);
        host=new FrameLayout(g.app);
        host.setPadding(pad,pad,pad,pad);
        GradientDrawable surface=new GradientDrawable();
        surface.setColor(Color.WHITE);surface.setCornerRadius(dp(g.app,battery?30:48));
        content.setBackground(surface);content.setElevation(dp(g.app,battery?7:5));
        content.setOutlineSpotShadowColor(0x64131f31);content.setOutlineAmbientShadowColor(0x68131f31);
        content.setClipToOutline(true);
        host.addView(content,new FrameLayout.LayoutParams(w,h,Gravity.CENTER));
        host.setOnClickListener(v->close());
        WindowManager.LayoutParams params=new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
        params.y=dp(g.app,battery?4:58);
        params.setTitle(battery?"LibrePods battery":"LibrePods notice");
        content.setAlpha(0f);content.setTranslationY(dp(g.app,battery?14:6));
        wm.addView(host,params);
        content.animate().alpha(1f).translationY(0).setInterpolator(ease).setDuration(battery?295:170).start();
        g.h.postDelayed(exit,battery?5600:3900);
        return true;
    }
    void refresh(Logic.Battery next){if(card!=null)card.update(next);}
    void closePower(){if(card!=null)close();}
    void closeNotice(boolean includeDemo){if(card==null&&(includeDemo||!demoNotice))close();}
    void close(){
        g.h.removeCallbacks(exit);
        if(host!=null){
            try{wm.removeViewImmediate(host);}catch(RuntimeException ignored){}
        }
        host=null;card=null;demoNotice=false;
    }
}
