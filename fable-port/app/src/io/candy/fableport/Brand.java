package io.candy.fableport;

import android.content.Context;
import android.graphics.*;
import java.util.ArrayList;

/** Common paper, ink, type and original candy illustration. */
final class Brand {
    static final int INK=0xff201620, PAPER=0xfffff3da, PINK=0xffff3976,
            CHERRY=0xffa40b39, YELLOW=0xffffcf35, PLUM=0xff402339, SOFT=0xffe7cddd;
    static final int TRANSITION_MS=155;
    private static Typeface display,body,lettering;
    private static final ArrayList<Path> art=new ArrayList<>();
    private static final Paint mark=new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final int[] colors={0xff201620,0xffFFF3DA,0xffFCAC80,0xff201620,0xffA40B39,0xffFF3976,0xffFFF3DA,0xffFFB2BE,0xffFFF3DA,0xff201620,0xffFFCF35};
    private static Typeface load(Context c,String name,String fallback) {
        try {return Typeface.createFromAsset(c.getAssets(),"type/"+name+".ttf");}
        catch(RuntimeException ignored){return Typeface.create(fallback,Typeface.NORMAL);}
    }
    static Typeface display(Context c){
        if(display==null)display=load(c,"BarlowCondensed-ExtraBold","sans-serif-black");
        return display;
    }
    static Typeface lettering(Context c){
        if(lettering==null)lettering=load(c,"BarlowCondensed-BlackItalic","sans-serif-black");
        return lettering;
    }
    static Typeface body(Context c){
        if(body==null)body=load(c,"Barlow-SemiBold","sans-serif-medium");
        return body;
    }
    static void symbol(Canvas c,RectF box) {
        float u=Math.min(box.width()/96f,box.height()/120f);
        c.save();c.translate(box.centerX(),box.centerY());c.scale(u,u);c.translate(-60,-60);
        mark.setStyle(Paint.Style.FILL);
        for(int i=0;i<colors.length;i++){mark.setColor(colors[i]);c.drawPath(art.get(i),mark);}
        c.restore();
    }
    static void wordmark(Canvas c,RectF box) {
        mark.setTypeface(display!=null?display:Typeface.DEFAULT_BOLD);
        mark.setTextSize(90);mark.setTextSkewX(-.17f);mark.setTextAlign(Paint.Align.CENTER);
        String title="LOLLIPOP NATIVE";
        float u=Math.min(box.width()/(mark.measureText(title)+25),box.height()/87f);
        c.save();c.translate(box.centerX(),box.centerY());c.scale(u,u);
        mark.setStyle(Paint.Style.STROKE);mark.setStrokeJoin(Paint.Join.ROUND);
        mark.setStrokeWidth(12);mark.setColor(INK);c.drawText(title,-5,34,mark);
        mark.setStyle(Paint.Style.FILL);mark.setColor(PAPER);c.drawText(title,-5,32,mark);
        mark.setTextSkewX(0);c.restore();
    }
    static {
        Path p;
        p=new Path();
        p.moveTo(38,68);
        p.lineTo(51,73);
        p.lineTo(30,114);
        p.quadTo(28,119,23,117);
        p.lineTo(18,114);
        p.quadTo(14,111,17,106);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(40,72);
        p.lineTo(46,75);
        p.lineTo(25,113);
        p.lineTo(20,110);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(45,76);
        p.lineTo(47,77);
        p.lineTo(26,114);
        p.lineTo(24,113);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(60,86);
        p.cubicTo(36,86,16,68,16,43);
        p.cubicTo(16,18,35,1,59,1);
        p.cubicTo(83,1,103,19,103,43);
        p.cubicTo(103,68,85,86,60,86);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(59,81);
        p.cubicTo(37,81,21,63,21,43);
        p.cubicTo(21,22,38,6,59,6);
        p.cubicTo(81,6,98,23,98,43);
        p.cubicTo(98,64,80,81,59,81);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(59,75);
        p.cubicTo(40,75,22,61,22,42);
        p.cubicTo(22,21,39,6,59,6);
        p.cubicTo(80,6,96,20,96,38);
        p.cubicTo(96,59,79,75,59,75);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(31,58);
        p.cubicTo(22,40,31,18,49,13);
        p.cubicTo(67,7,89,19,88,39);
        p.cubicTo(88,56,73,66,60,62);
        p.cubicTo(48,58,44,46,50,38);
        p.cubicTo(55,31,67,32,68,40);
        p.cubicTo(69,45,64,48,60,46);
        p.cubicTo(63,46,63,42,60,42);
        p.cubicTo(55,43,56,50,62,52);
        p.cubicTo(72,55,80,43,76,33);
        p.cubicTo(72,21,57,18,46,25);
        p.cubicTo(29,36,33,62,52,74);
        p.cubicTo(43,72,35,67,31,58);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(74,15);
        p.quadTo(87,20,88,36);
        p.quadTo(80,37,76,32);
        p.quadTo(73,24,64,22);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(33,26);
        p.quadTo(40,13,54,12);
        p.quadTo(61,13,54,17);
        p.quadTo(41,19,36,28);
        p.quadTo(32,31,33,26);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(85,49);
        p.lineTo(90,61);
        p.lineTo(104,64);
        p.lineTo(92,71);
        p.lineTo(90,84);
        p.lineTo(83,74);
        p.lineTo(69,72);
        p.lineTo(80,64);
        p.close();
        art.add(p);
        p=new Path();
        p.moveTo(85,57);
        p.lineTo(88,64);
        p.lineTo(97,65);
        p.lineTo(89,69);
        p.lineTo(88,77);
        p.lineTo(84,71);
        p.lineTo(76,70);
        p.lineTo(83,66);
        p.close();
        art.add(p);
    }
    private Brand(){}
}
