package org.offlineconnect;

public final class ThemePaletteTest {
    private static int checks;
    private static void check(boolean ok,String what){checks++;if(!ok)throw new AssertionError(what);}
    private static double linear(int channel){double c=channel/255.0;return c<=0.04045?c/12.92:Math.pow((c+0.055)/1.055,2.4);}
    private static double luminance(int color){return 0.2126*linear(color>>>16&255)+0.7152*linear(color>>>8&255)+0.0722*linear(color&255);}
    private static double contrast(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
    private static void text(int foreground,int background,String label){
        double ratio=contrast(foreground,background);
        check(ratio>=4.5,label+" contrast "+ratio+" < 4.5");
    }
    public static void main(String[] args){
        java.util.HashSet<Integer> accentColors=new java.util.HashSet<>();
        check(ThemePalette.NAMES.length==6,"six themes");
        check(ThemePalette.get(0,false).id==3&&ThemePalette.get(7,true).id==3,"invalid theme falls back to Material You");
        for(int i=1;i<=6;i++)for(boolean dark:new boolean[]{false,true}){
            ThemePalette p=ThemePalette.get(i,dark);String name=p.name+(dark?" dark":" light");
            check(p.id==i&&p.dark==dark,name+" identity");
            check(accentColors.add(p.accent),name+" distinct accent");
            text(p.fg,p.bg,name+" primary text");text(p.fg,p.panel,name+" panel text");
            text(p.muted,p.bg,name+" muted text");text(p.muted,p.panel,name+" panel muted text");
            text(p.onAccent,p.accent,name+" active buttons and outgoing messages");
            text(p.fg,p.accentLight,name+" tonal buttons");
            text(p.onAccent,p.radarEnd,name+" radar center");
            check(p.cardRadius>=16&&p.buttonRadius>=12,name+" shapes");
            check(p.radarStyle>=0&&p.radarStyle<=2,name+" radar geometry");
            check(p.dialogStyle()!=0,name+" dialog theme");
        }
        check(ThemePalette.blend(0xff000000,0xffffffff,0f)==0xff000000,"gradient origin");
        check(ThemePalette.blend(0xff000000,0xffffffff,1f)==0xffffffff,"gradient destination");
        System.out.println("ThemePaletteTest: "+checks+" checks passed across 12 appearances");
    }
}
