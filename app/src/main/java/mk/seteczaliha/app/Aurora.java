package mk.seteczaliha.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.widget.Button;

final class Aurora {
    static final int BLACK=0xFF06070A, PANEL=0xFF15151D, MINT=0xFF81E6D3, LILAC=0xFFCEAFFF;
    static boolean enabled(Context context) {
        return context.getSharedPreferences("setec_preferences",Context.MODE_PRIVATE)
                .getBoolean("aurora_black",true);
    }
    static void prepare(Activity a) {
        a.setTheme(enabled(a) ? R.style.AuroraBlack : android.R.style.Theme_Material_Light_NoActionBar);
    }
    static AlertDialog.Builder dialog(Activity a) {
        return enabled(a) ? new AlertDialog.Builder(a,R.style.AuroraDialog) : new AlertDialog.Builder(a);
    }
    static void button(Button b, int original) {
        if(!enabled(b.getContext())) return;
        boolean primary=original==0xFF087DE5 || original==0xFF167CB7 || original==0xFF6153A9
                || original==0xFF258BFF || original==0xFF197EC2 || original==0xFFF5821E;
        GradientDrawable bg=new GradientDrawable();
        float density=b.getResources().getDisplayMetrics().density;
        bg.setCornerRadius(14*density);
        if(primary){
            bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            bg.setColors(new int[]{0xFFF5A8E0,0xFFC8A7FF,0xFF90CAFF});
        }else{
            bg.setColor(PANEL);
            bg.setStroke(Math.max(1,Math.round(density)),0xFF43424F);
        }
        b.setBackgroundTintList(null);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x336D55A6),bg,null));
        b.setTextColor(primary?BLACK:LILAC);
    }
    static int palette(int color){
        switch(color){
            case 0xFF080D14: case 0xFF0B1423: case 0xFF0A121F: return BLACK;
            case 0xFF12374E: case 0xFF163B4B: return 0xFF133433;
            case 0xFF252443: case 0xFF20204A: return 0xFF2D203B;
            case 0xFF55BFFF: case 0xFF36C5FF: case 0xFF78D9B4: return MINT;
            case 0xFFAA9AFF: case 0xFF51B9FF: case 0xFF58BFFF: return LILAC;
            case 0xFF2B5B86: case 0xFF1D7298: case 0xFF514C88: case 0xFF365979:
            case 0xFF314A68: case 0xFF2C5575: return 0xFF494056;
            case 0xFF101F35: case 0xFF111D2B: case 0xFF0B1827: case 0xFF102338:
            case 0xFF17283D: case 0xFF101A29: case 0xFF15283B: case 0xFF101D2C:
            case 0xFF142335: return PANEL;
            default: return color;
        }
    }
}
