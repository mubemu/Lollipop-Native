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
import java.util.Locale;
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
        step=model.cover?64:Math.min(88,542f/Math.max(1,count));
        top=model.cover?41:model.waiting?475:count<3?393:Math.max(54,327-step*count/2);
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
            if(model.cover)position(items[i],measure,645-i*7,top+(i==0?0:108+(i-1)*step+(i==7?17:0)),586+(i*7),i==0?105:step);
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
    private void coverRow(Canvas c,int index,Entry entry,float w,float h,boolean focused){
        boolean play=index==0;
        int fg=focused?PAPER:INK;
        if(focused||play){
            art.polygon(c,PINK,16,12,w,7,w-19,h,w*.37f,h-4,0,h-1);
            art.polygon(c,focused?INK:YELLOW,20,3,w-4,3,w-22,h-6,2,h-6);
            art.polygon(c,focused?YELLOW:INK,27,3,35,3,17,h-6,9,h-6);
        }else if(index==7)c.drawLine(23,0,w-22,0,art.line(0x62201620,2));
        float cy=h/2-1;
        int icon=focused?YELLOW:index==7?CHERRY:PLUM;
        art.glyph(c,index,66,cy,play?39:29,icon);
        art.text(c,entry.name.toUpperCase(Locale.ROOT),play?art.script:art.display,
                play?67:37,107,cy+(play?23:13),w-195,fg);
        if(focused||play)art.glyph(c,9,w-59,cy,play?45:32,focused?YELLOW:INK);
    }
    private void standardRow(Canvas c,Entry entry,float w,float h,boolean focused){
        int ink=entry.disabled?0xff705e5e:INK;
        float mid=h*.5f;
        if(focused){
            art.polygon(c,entry.disabled?0xff685866:INK,17,2,w,2,w-17,h-2,0,h-2);
            art.polygon(c,YELLOW,18,2,27,2,10,h-2,1,h-2);
            ink=PAPER;
        }else c.drawLine(21,h-1,w-21,h-1,art.line(0x33201620,1.5f));
        boolean has=!entry.value.isEmpty();
        art.text(c,entry.name,art.display,Math.min(h*.5f,36)*scaleText,39,mid+11,
                entry.adjust?318:has?w-315:w-127,ink);
        int accent=entry.disabled?ink:focused?YELLOW:CHERRY;
        if(entry.adjust&&!entry.disabled){
            art.glyph(c,10,w-265,mid,27,accent);
            art.glyph(c,9,w-42,mid,27,accent);
            art.center(c,entry.value,art.body,26*scaleText,w-154,mid+9,188,accent);
        }else{
            if(has)art.right(c,entry.value,art.body,24*scaleText,w-84,mid+8,200,accent);
            if(!entry.disabled)art.glyph(c,entry.checked?8:9,w-45,mid,30,accent);
        }
    }
    private void prompt(Canvas c,String key,String caption,float w,float h,boolean pressed){
        int color=pressed?PINK:key.equals("A")||key.equals("START")?YELLOW:PAPER;
        float mid=h*.5f;
        boolean start=key.length()>1;
        if(start)c.drawRoundRect(5,mid-16,78,mid+16,7,7,art.fill(color));
        else c.drawCircle(27,mid,18,art.fill(color));
        art.center(c,key,art.display,start?21:26,start?41:27,mid+(start?7:9),start?66:26,INK);
        art.text(c,caption,art.body,25*scaleText,start?91:56,mid+8,w-(start?98:62),PAPER);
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
        art.section(c);
        String[] lines=model.title.toUpperCase(Locale.ROOT).split("\n");
        float y=225;
        for(String line:lines){
            art.text(c,line,art.script,86,45,y,385,PAPER);
            y+=76;
        }
        if(!model.caption.isEmpty())art.text(c,model.caption,art.display,28,51,y-27,350,YELLOW);
        if(!model.rows.isEmpty()&&!model.waiting){
            Entry row=model.rows.get(current);
            art.text(c,row.name,art.display,30,51,415,350,YELLOW);
            paragraph(c,row.hint,51,456,342,5,PAPER,24);
        }else if(!model.status.isEmpty())paragraph(c,model.status,52,438,345,5,PAPER,24);
        if(model.waiting||model.rows.size()<=2){
            if(model.waiting){
                art.text(c,model.progress<0?"Please wait":(model.progress/10)+"%",art.script,
                        73,570,176,620,INK);
                c.drawRect(573,209,1171,223,art.fill(0x26201620));
                float length=model.progress<0?60:598*Math.max(0,Math.min(1000,model.progress))/1000f;
                c.drawRect(573,209,573+length,223,art.fill(CHERRY));
                paragraph(c,model.intro,574,281,598,4,PLUM,27);
            }else paragraph(c,model.intro,565,138,625,7,INK,29);
        }else if(!model.intro.isEmpty()){
            art.text(c,model.intro,art.body,24,557,top-17,644,CHERRY);
        }
    }
    @Override protected void onDraw(Canvas c){
        c.drawColor(PAPER);
        if(model==null)return;
        c.save();c.translate(originX,originY);c.scale(unit,unit);
        if(model.cover){
            art.cover(c);
            art.polygon(c,INK,64,541,512,541,501,593,53,593);
            art.center(c,model.caption,art.display,28,282,576,410,PAPER);
        }else sectionTitle(c);
        c.drawRect(-originX/unit,639,(getWidth()-originX)/unit,(getHeight()-originY)/unit,art.fill(INK));
        c.drawRect(-originX/unit,636,(getWidth()-originX)/unit,640,art.fill(PINK));
        float cap=model.editor?640:820;
        String footer=model.summary;
        if(!model.editor&&!model.cover&&!model.waiting&&model.rows.size()<=2)footer=model.status;
        art.text(c,footer,art.body,24*scaleText,48,689,cap,PAPER);
        c.restore();
    }
}
