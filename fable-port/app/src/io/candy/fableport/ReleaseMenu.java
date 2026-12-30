package io.candy.fableport;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import java.util.ArrayList;
import java.util.List;
import static io.candy.fableport.MenuArt.*;
import static io.candy.fableport.Brand.*;

/** A fixed print grid with independent, accessible button targets for touch and controller. */
final class ReleaseMenu extends ViewGroup {
    interface Input {
        void choose(int row,int direction);
        void back();
        void apply();
        void defaults();
    }
    static final class Entry {
        final String name,value,hint;
        boolean checked,adjust,disabled;
        Entry(String name,String value,String hint){
            this.name=name;this.value=value;this.hint=hint;
        }
        Entry checked(boolean yes){checked=yes;return this;}
        Entry adjustable(){adjust=true;return this;}
        Entry disabled(boolean yes){disabled=yes;return this;}
    }
    static final class Model {
        String id="",title="",caption="",intro="",summary="",status="",action="Select";
        boolean cover,editor,waiting,positive;
        int progress=-1;
        final List<Entry> rows=new ArrayList<>();
        Entry add(String name,String value,String hint){
            Entry e=new Entry(name,value,hint);
            rows.add(e);return e;
        }
        Entry add(String name,String hint){return add(name,"",hint);}
    }
    private final MenuArt art;
    private final Input input;
    private final TextPaint para=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Element[] items=new Element[9];
    private final Element select,back,defaults,apply;
    private Model model;
    private float unit=1,originX,originY,step,top;
    private int current;
    private float scaleText=1;
    private int previous=-1;
    private final class Element extends View {
        final int index;
        int direction=1;
        Element(int index){
            super(ReleaseMenu.this.getContext());
            this.index=index;
            setFocusable(false);setClickable(true);setSoundEffectsEnabled(false);
            setOnClickListener(v->{
                if(index==-1)input.back();
                else if(index==-2)input.defaults();
                else if(index==-3)input.apply();
                else input.choose(index==-4?current:index,direction);
                direction=1;
            });
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            addView(this);
        }
        @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo n){
            super.onInitializeAccessibilityNodeInfo(n);
            if(isEnabled()&&index>=0&&index<model.rows.size()&&model.rows.get(index).adjust){
                n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                n.setScrollable(true);
            }
        }
        @Override public boolean performAccessibilityAction(int action,android.os.Bundle args){
            if(index>=0&&isEnabled()&&index<model.rows.size()&&model.rows.get(index).adjust&&
                    (action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD||
                     action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)){
                input.choose(index,action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD?-1:1);
                return true;
            }
            return super.performAccessibilityAction(action,args);
        }
        void bind(boolean shown,boolean enabled,String label){
            setVisibility(shown?VISIBLE:GONE);setEnabled(enabled);setContentDescription(label);
            invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&index>=0&&index<model.rows.size()){
                boolean adjust=model.rows.get(index).adjust;
                direction=adjust&&e.getX()>getWidth()*.47f&&e.getX()<getWidth()*.69f?-1:1;
            }
            return super.onTouchEvent(e);
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
        @Override protected void onDraw(Canvas c){
            c.save();c.scale(unit,unit);
            float w=getWidth()/unit,h=getHeight()/unit;
            if(index>=0&&index<model.rows.size()){
                boolean focused=current==index;
                if(isPressed()&&isEnabled()){
                    c.scale(.978f,.95f,w/2,h/2);
                }
                Entry e=model.rows.get(index);
                if(model.cover)coverRow(c,index,e,w,h,focused);
                else standardRow(c,e,w,h,focused);
            }else if(index<0){
                String key=index==-1?"B":index==-2?"X":index==-3?"START":"A";
                String caption=index==-1?(model.cover?"Exit":model.editor?"Cancel":"Back"):
                        index==-2?"Defaults":index==-3?"Apply":model.action;
                prompt(c,key,caption,w,h,isPressed());
            }
            c.restore();
        }
    }

    ReleaseMenu(Context context,Input input){
        super(context);
        this.input=input;
        art=new MenuArt(context);
        setFocusable(true);setFocusableInTouchMode(true);setWillNotDraw(false);
        setClipChildren(false);setMotionEventSplittingEnabled(false);
        for(int i=0;i<items.length;i++)items[i]=new Element(i);
        back=new Element(-1);defaults=new Element(-2);apply=new Element(-3);select=new Element(-4);
    }
    void show(Model next,int focus){
        boolean change=model==null||!model.id.equals(next.id);
        int old=current;current=Math.max(0,Math.min(focus,next.rows.size()-1));
        model=next;
        setAccessibilityPaneTitle(next.cover?"Lollipop Native":next.title);
        String hint=next.rows.isEmpty()?next.intro:next.rows.get(current).hint;
        setContentDescription((next.cover?next.caption:next.title)+". "+next.status+". "+next.intro+" "+hint);
        for(int i=0;i<items.length;i++){
            Element v=items[i];Entry e=i<next.rows.size()?next.rows.get(i):null;
            v.bind(e!=null,e!=null&&!e.disabled,e==null?"":e.name+" "+e.value+
                    (e.checked?", selected. ":". ")+e.hint);
            v.setSelected(i==current);
        }
        back.bind(!next.waiting,true,next.cover?"Exit":next.editor?"Cancel":"Back");
        defaults.bind(next.editor,true,"Restore defaults");
        apply.bind(next.editor,true,"Apply settings");
        select.bind(!next.editor&&!next.rows.isEmpty(),true,next.action);
        if(ValueAnimator.areAnimatorsEnabled()&&isAttachedToWindow()){
            if(change){
                animate().cancel();
                setAlpha(.67f);
                animate().alpha(1).setDuration(TRANSITION_MS).start();
            }
            if((change||old!=current)&&!next.rows.isEmpty()){
                Element v=items[current];
                v.animate().cancel();v.setTranslationX(9*unit);
                v.animate().translationX(0).setDuration(TRANSITION_MS).start();
            }
            if(previous>=0&&previous!=current){items[previous].animate().cancel();items[previous].setTranslationX(0);}
        }
        previous=current;
        requestLayout();invalidate();
    }
    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets){
        Insets safe=insets.getInsets(WindowInsets.Type.displayCutout()|WindowInsets.Type.systemBars());
        setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
    }
    @Override protected void onMeasure(int w,int h){
        int width=MeasureSpec.getSize(w),height=MeasureSpec.getSize(h);
        setMeasuredDimension(width,height);
        float usableW=width-getPaddingLeft()-getPaddingRight(),usableH=height-getPaddingTop()-getPaddingBottom();
        unit=Math.max(.01f,Math.min(usableW/1280f,usableH/720f));
        originX=getPaddingLeft()+(usableW-1280*unit)/2;
        originY=getPaddingTop()+(usableH-720*unit)/2;
        scaleText=Math.min(1.2f,Math.max(1,getResources().getConfiguration().fontScale));
        if(model==null)return;
        int count=model.rows.size();
        step=model.cover?67:Math.min(82,536f/Math.max(1,count));
        top=model.cover?37:model.waiting?474:count<3?410:Math.max(56,327-step*count/2);
        layoutTargets(true);
    }
    private void position(Element item,boolean measure,float x,float y,float w,float h){
        if(item.getVisibility()!=VISIBLE)return;
        int l=Math.round(originX+x*unit),t=Math.round(originY+y*unit);
        int r=Math.round(originX+(x+w)*unit),b=Math.round(originY+(y+h)*unit);
        if(measure)item.measure(MeasureSpec.makeMeasureSpec(r-l,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(b-t,MeasureSpec.EXACTLY));
        else item.layout(l,t,r,b);
    }
    private void layoutTargets(boolean measure){
        for(int i=0;i<model.rows.size();i++){
            if(model.cover)position(items[i],measure,536,top+i*step+(i>0?14:0)+(i==7?14:0),690,step);
            else position(items[i],measure,534,top+step*i,690,step);
        }
        position(back,measure,model.editor?715:901,641,150,79);
        position(defaults,measure,865,641,174,79);
        position(apply,measure,1040,641,190,79);
        position(select,measure,1053,641,187,79);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        if(model!=null)layoutTargets(false);
    }
    private void focusFill(Canvas c,float w,float h){
        c.drawRoundRect(0,2,w,h-2,9,9,art.fill(SELECTION));
        c.drawRoundRect(0,11,5,h-11,2.5f,2.5f,art.fill(EMPHASIS));
    }
    private void coverRow(Canvas c,int index,Entry entry,float w,float h,boolean focused){
        float mid=h*.5f;
        if(focused)focusFill(c,w,h);
        int tint=focused?EMPHASIS:0xff675e68;
        art.glyph(c,index,42,mid,25,tint);
        art.text(c,entry.name,art.body,29*scaleText,83,mid+10,w-160,focused?EMPHASIS:LABEL);
        if(focused)art.glyph(c,9,w-37,mid,26,EMPHASIS);
    }
    private void standardRow(Canvas c,Entry entry,float w,float h,boolean focused){
        int ink=entry.disabled?0xff7c747e:focused?EMPHASIS:LABEL;
        float mid=h*.5f;
        if(focused)focusFill(c,w,h);
        boolean has=!entry.value.isEmpty();
        art.text(c,entry.name,art.body,Math.min(h*.46f,27)*scaleText,26,mid+9,
                entry.adjust?340:has?w-296:w-96,ink);
        int accent=entry.disabled?ink:focused?EMPHASIS:0xff625967;
        if(entry.adjust&&!entry.disabled){
            art.glyph(c,10,w-255,mid,22,accent);
            art.glyph(c,9,w-31,mid,22,accent);
            art.center(c,entry.value,art.body,24*scaleText,w-142,mid+8,180,accent);
        }else{
            if(has)art.right(c,entry.value,art.body,23*scaleText,w-65,mid+8,204,accent);
            if(!entry.disabled)art.glyph(c,entry.checked?8:9,w-31,mid,24,accent);
        }
    }
    private void prompt(Canvas c,String key,String caption,float w,float h,boolean pressed){
        boolean emphasis=key.equals("A")||key.equals("START");
        int color=pressed?0xffffffff:emphasis?ACCENT:0xffe4dfe5;
        float mid=h*.5f;
        boolean start=key.length()>1;
        if(start)c.drawRoundRect(5,mid-15,78,mid+15,7,7,art.fill(color));
        else c.drawCircle(27,mid,16,art.fill(color));
        art.center(c,key,art.body,start?16:21,start?41:27,mid+(start?6:7),start?66:26,PANEL);
        art.text(c,caption,art.body,22*scaleText,start?91:53,mid+7,w-(start?98:62),CANVAS);
    }
    private void paragraph(Canvas c,String text,float x,float y,float width,int lines,int color,float size){
        if(text.isEmpty())return;
        para.setTypeface(art.body);para.setColor(color);para.setTextSize(size*scaleText);
        float spacing=para.getTextSize()*1.21f;
        int start=0;
        while(start<text.length()&&lines>0){
            int stop=text.indexOf('\n',start);
            if(stop<0)stop=text.length();
            int end=Math.min(stop,start+Math.max(1,para.breakText(text,start,stop,true,width,null)));
            if(end<stop&&text.charAt(end)!=' '){
                int word=text.lastIndexOf(' ',end);
                if(word>start)end=word;
            }
            if(lines==1&&end<text.length()){
                String last=text.substring(start).replace('\n',' ');
                c.drawText(TextUtils.ellipsize(last,para,width,TextUtils.TruncateAt.END).toString(),x,y,para);
            }else c.drawText(text,start,end,x,y,para);
            y+=spacing;lines--;
            start=end;
            if(start==stop&&start<text.length())start++;
            while(start<text.length()&&text.charAt(start)==' ')start++;
        }
    }
    private void sectionTitle(Canvas c){
        String[] lines=model.title.split("\n");
        float y=218;
        for(String line:lines){
            art.text(c,line,art.body,48,55,y,377,CANVAS);
            y+=53;
        }
        if(!model.caption.isEmpty())art.text(c,model.caption,art.body,23,56,y-4,370,ACCENT);
        if(!model.rows.isEmpty()&&!model.waiting){
            Entry row=model.rows.get(current);
            paragraph(c,row.hint,56,418,365,6,MUTED,24);
        }else if(!model.status.isEmpty())paragraph(c,model.status,56,402,365,6,MUTED,24);
        if(model.waiting||model.rows.size()<=2){
            if(model.waiting){
                art.text(c,model.progress<0?"Please wait":(model.progress/10)+"%",art.body,54,561,176,620,LABEL);
                c.drawRoundRect(561,207,1195,215,4,4,art.fill(0x19201620));
                float length=model.progress<0?60:634*Math.max(0,Math.min(1000,model.progress))/1000f;
                c.drawRoundRect(561,207,561+length,215,4,4,art.fill(EMPHASIS));
                paragraph(c,model.intro,562,277,624,5,LABEL,27);
            }else paragraph(c,model.intro,562,125,626,8,LABEL,27);
        }else if(!model.intro.isEmpty()){
            art.text(c,model.intro,art.body,22,560,top-16,644,EMPHASIS);
        }
    }
    @Override protected void onDraw(Canvas c){
        c.drawColor(CANVAS);
        if(model==null)return;
        c.save();c.translate(originX,originY);c.scale(unit,unit);
        art.section(c);
        if(model.cover){
            Entry row=model.rows.get(current);
            art.text(c,current==0?model.caption:row.name,art.body,46,55,249,381,CANVAS);
            paragraph(c,row.hint,57,306,365,6,MUTED,24);
            art.text(c,"v1.1.0",art.body,19,57,588,312,0xffbdb6c2);
            for(float y:new float[]{top+step+7,top+step*7+21})
                c.drawLine(540,y,1220,y,art.line(0x25201620,1));
        }else sectionTitle(c);
        c.drawRect(-originX/unit,639,(getWidth()-originX)/unit,(getHeight()-originY)/unit,art.fill(PANEL));
        c.drawLine(-originX/unit,639,(getWidth()-originX)/unit,639,art.line(0x22ffffff,1));
        float cap=model.editor?640:820;
        String footer=model.summary;
        if(!model.editor&&!model.cover&&!model.waiting&&model.rows.size()<=2)footer=model.status;
        art.text(c,footer,art.body,22*scaleText,55,688,cap,0xffe1dce3);
        c.restore();
    }
}
