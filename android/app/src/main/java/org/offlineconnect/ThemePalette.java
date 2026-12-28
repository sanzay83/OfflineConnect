package org.offlineconnect;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Lightweight, native view themes. Colors are opaque to keep text readable over every surface. */
final class ThemePalette {
    static final int DEFAULT_ID=3;
    static final String PREFS="MainActivity", KEY_ID="themeId", KEY_DARK="dark";
    static final String[] NAMES={"Neon Pulse","Liquid Glass","Material You","Ocean Minimal","Sunset Soft","Slate Pro"};
    static final String[] DESCRIPTIONS={"Electric cyan • midnight navy","Frosted lavender • icy cyan","Sage green • warm cream","Cobalt blue • crisp white","Terracotta • soft apricot","Violet • slate grey"};
    final int id,bg,panel,fg,muted,accent,accentLight,outline,onAccent,radarBg,radarRing,radarEnd,buttonRadius,cardRadius,radarStyle;
    final boolean dark;
    final String name;

    private ThemePalette(int id,boolean dark,int bg,int panel,int fg,int muted,int accent,int accentLight,int outline,
                         int onAccent,int radarBg,int radarRing,int radarEnd,int buttonRadius,int cardRadius,int radarStyle){
        this.id=id;this.dark=dark;this.name=NAMES[id-1];this.bg=bg;this.panel=panel;this.fg=fg;this.muted=muted;
        this.accent=accent;this.accentLight=accentLight;this.outline=outline;this.onAccent=onAccent;
        this.radarBg=radarBg;this.radarRing=radarRing;this.radarEnd=radarEnd;this.buttonRadius=buttonRadius;this.cardRadius=cardRadius;this.radarStyle=radarStyle;
    }
    static ThemePalette get(int id,boolean dark){
        if(id<1||id>NAMES.length)id=DEFAULT_ID;
        switch(id){
            case 1:return dark?
                new ThemePalette(1,true,0xff081323,0xff102239,0xffeefaff,0xffabc4d4,0xff22dae9,0xff193f50,0xff3b6077,0xff05232b,0xff0a2036,0xff22798b,0xff00a2c7,14,18,0):
                new ThemePalette(1,false,0xffeefbfd,0xfffeffff,0xff112b3a,0xff466575,0xff006a83,0xffd6f3f7,0xffa3cbd2,0xffffffff,0xffe2f7fa,0xff65b4c4,0xff005077,14,18,0);
            case 2:return dark?
                new ThemePalette(2,true,0xff171a31,0xff262943,0xfff5f2ff,0xffc2c2db,0xffaeb0ff,0xff353e60,0xff5a5e80,0xff20214f,0xff242841,0xff686f9b,0xff8ce4e8,24,28,1):
                new ThemePalette(2,false,0xfff0effd,0xfffcfaff,0xff28204c,0xff5b5476,0xff5e40bc,0xffe3def8,0xffc5c1ea,0xffffffff,0xffe6e0fb,0xffafa9df,0xff6356c2,24,28,1);
            case 4:return dark?
                new ThemePalette(4,true,0xff0d192d,0xff182945,0xfff0f6ff,0xffb4c7e2,0xff91bcff,0xff233d61,0xff426086,0xff102a53,0xff142942,0xff4b76ad,0xff70aaff,12,16,0):
                new ThemePalette(4,false,0xfff6faff,0xffffffff,0xff112745,0xff4e6782,0xff1558bf,0xffdfeaff,0xffb6cbea,0xffffffff,0xffe7f1ff,0xff82b0ed,0xff164999,12,16,0);
            case 5:return dark?
                new ThemePalette(5,true,0xff261a16,0xff392923,0xfffff4eb,0xffe1c0ad,0xffffb493,0xff5c382c,0xff765349,0xff462219,0xff3e2820,0xff98644c,0xffed9b80,24,30,2):
                new ThemePalette(5,false,0xfffff7ee,0xfffffcf7,0xff3f2119,0xff765649,0xffa8452a,0xfffce3d2,0xffe7c6b5,0xffffffff,0xffffe9da,0xfff3bf9f,0xff983c24,24,30,2);
            case 6:return dark?
                new ThemePalette(6,true,0xff1b1a24,0xff262531,0xfff3effa,0xffc7c0d7,0xffc7a6ff,0xff423350,0xff605670,0xff30204b,0xff30283c,0xff776391,0xffb18ae9,12,16,2):
                new ThemePalette(6,false,0xfff7f6fa,0xffffffff,0xff2a2635,0xff5f596d,0xff6941a5,0xffebe3f6,0xffd7cfe3,0xffffffff,0xfff0e9f8,0xffccbbdf,0xff573695,12,16,2);
            default:return dark?
                new ThemePalette(3,true,0xff19231d,0xff253229,0xfff2f5ed,0xffc0cdbf,0xffa8d0ab,0xff344e3a,0xff526956,0xff163a24,0xff263b2c,0xff567c59,0xff8fbc94,22,28,2):
                new ThemePalette(3,false,0xfff7f6ec,0xfffffff8,0xff233527,0xff536654,0xff356840,0xffdcebd7,0xffc4d5be,0xffffffff,0xffe8f0df,0xffbbd4b0,0xff2c5838,22,28,2);
        }
    }
    static SharedPreferences preferences(Context context){return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    static ThemePalette read(Context context){
        boolean systemDark=(context.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        SharedPreferences prefs=preferences(context);
        return get(prefs.getInt(KEY_ID,DEFAULT_ID),prefs.getBoolean(KEY_DARK,systemDark));
    }
    static int blend(int first,int second,float ratio){
        float r=Math.max(0f,Math.min(1f,ratio));
        int red=Math.round(((first>>16)&255)*(1-r)+((second>>16)&255)*r),green=Math.round(((first>>8)&255)*(1-r)+((second>>8)&255)*r),blue=Math.round((first&255)*(1-r)+(second&255)*r);
        return 0xff000000|(red<<16)|(green<<8)|blue;
    }
    int ripple(){return (accent&0x00ffffff)|0x33000000;}
    int badgeFg(){return fg;}
    void applyWindow(Activity activity){
        activity.getWindow().setStatusBarColor(bg);activity.getWindow().setNavigationBarColor(bg);
        activity.getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    int dialogStyle(){
        switch(id){
            case 1:return dark?R.style.OCDialogNeonDark:R.style.OCDialogNeonLight;
            case 2:return dark?R.style.OCDialogGlassDark:R.style.OCDialogGlassLight;
            case 4:return dark?R.style.OCDialogOceanDark:R.style.OCDialogOceanLight;
            case 5:return dark?R.style.OCDialogSunsetDark:R.style.OCDialogSunsetLight;
            case 6:return dark?R.style.OCDialogSlateDark:R.style.OCDialogSlateLight;
            default:return dark?R.style.OCDialogMaterialDark:R.style.OCDialogMaterialLight;
        }
    }
    AlertDialog.Builder dialog(Activity activity){return new AlertDialog.Builder(activity,dialogStyle());}
    GradientDrawable background(){
        if(id==2)return new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{bg,blend(bg,radarRing,.20f),blend(bg,radarEnd,.15f)});
        if(id==5)return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{bg,blend(bg,radarBg,.35f)});
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{bg,bg});
    }
}
