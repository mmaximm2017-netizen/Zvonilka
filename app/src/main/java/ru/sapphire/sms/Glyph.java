package ru.sapphire.sms;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** One family of 24-unit outline icons for toolbar, fields and actions. */
final class Glyph extends Drawable {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final String type;
    private final int size;
    Glyph(String name,int color,int px){
        type=name; size=px; p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        setBounds(0,0,size,size);
    }
    private void line(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,p);}
    private void trace(Canvas c,float... xy){
        path.reset(); path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        c.drawPath(path,p);
    }
    @Override public void draw(Canvas c) {
        Rect r=getBounds();
        c.save(); c.translate(r.left,r.top); c.scale(r.width()/24f,r.height()/24f);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.85f);
        switch(type){
            case "back":p.setStrokeWidth(2.4f);trace(c,15,4.5f,7.5f,12,15,19.5f);break;
            case "next":trace(c,9,5,16,12,9,19);break;
            case "plus":p.setStrokeWidth(2.4f);line(c,4,12,20,12);line(c,12,4,12,20);break;
            case "x":line(c,6,6,18,18);line(c,18,6,6,18);break;
            case "check":p.setStrokeWidth(2.6f);trace(c,4,12,9.5f,17.5f,20.5f,6.5f);break;
            case "settings":
                line(c,3,7,6,7);line(c,12,7,21,7);c.drawCircle(9,7,2.7f,p);
                line(c,3,17,12,17);line(c,18,17,21,17);c.drawCircle(15,17,2.7f,p);break;
            case "history":
                c.drawArc(3,3,21,21,-150,309,false,p);trace(c,2,3.8f,2.5f,8.5f,7,8);
                trace(c,12,7,12,12,15.5f,14);break;
            case "time":case "clock":
                c.drawCircle(12,12,9.25f,p);trace(c,12,6.5f,12,12,15.5f,14.4f);break;
            case "calendar":
                c.drawRoundRect(3,4.5f,21,21,3.5f,3.5f,p);line(c,3,9,21,9);
                line(c,7.5f,2.5f,7.5f,6);line(c,16.5f,2.5f,16.5f,6);
                p.setStyle(Paint.Style.FILL);for(int i=0;i<5;i++)c.drawCircle(7.5f+(i%3)*4.5f,i<3?13:17,1.14f,p);break;
            case "repeat":
                path.reset();path.moveTo(4,11);path.quadTo(4,6,9,6);path.lineTo(20,6);c.drawPath(path,p);
                trace(c,17,3,20,6,17,9);path.reset();path.moveTo(20,13);path.quadTo(20,18,15,18);
                path.lineTo(4,18);c.drawPath(path,p);trace(c,7,15,4,18,7,21);break;
            case "send":
                trace(c,2.5f,10,21.5f,2.5f,14.2f,21.5f,10.6f,13.4f,2.5f,10);
                line(c,10.6f,13.4f,21,3);break;
            case "person":case "contact":
                boolean plus=type.equals("contact");float x=plus?9:12;
                c.drawCircle(x,7.4f,3.9f,p);
                path.reset();path.moveTo(x-6.7f,20);path.cubicTo(x-6.7f,12,x+6.7f,12,x+6.7f,20);
                c.drawPath(path,p);
                if(plus){line(c,16,11,22,11);line(c,19,8,19,14);}break;
            case "sim":
                path.reset();path.moveTo(6,2.5f);path.lineTo(13.5f,2.5f);
                path.lineTo(19.5f,8.5f);path.lineTo(19.5f,19.5f);
                path.quadTo(19.5f,21.5f,17.5f,21.5f);path.lineTo(6.5f,21.5f);
                path.quadTo(4.5f,21.5f,4.5f,19.5f);path.lineTo(4.5f,4.5f);path.quadTo(4.5f,2.5f,6,2.5f);
                c.drawPath(path,p);p.setStrokeWidth(1.4f);
                c.drawRoundRect(8,10,16,18,1.4f,1.4f,p);line(c,12,10,12,18);line(c,8,14,16,14);break;
            case "bell":
                path.reset();path.moveTo(4,17);path.quadTo(6,15,6,10);path.cubicTo(6,1,18,1,18,10);
                path.quadTo(18,15,20,17);path.close();c.drawPath(path,p);
                c.drawArc(9.8f,17,14.2f,21,-5,190,false,p);break;
            case "message":
                path.reset();path.moveTo(4,21);path.lineTo(5,16);path.cubicTo(-1,11,3,3,12,3);
                path.cubicTo(25,3,25,19,12,19);path.quadTo(10,19,8,18.3f);path.close();c.drawPath(path,p);
                p.setStyle(Paint.Style.FILL);for(int i=8;i<=16;i+=4)c.drawCircle(i,11,1,p);break;
        }
        c.restore();
    }
    @Override public int getIntrinsicWidth(){return size;}
    @Override public int getIntrinsicHeight(){return size;}
    @Override public void setAlpha(int a){p.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
