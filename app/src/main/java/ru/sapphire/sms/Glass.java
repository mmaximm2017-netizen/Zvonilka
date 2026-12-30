package ru.sapphire.sms;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** A single static background and its low-resolution optical diffusion layer.
 * Only the wallpaper is blurred. Text, controls and their edges remain sharp. */
final class Glass extends View {
    private final boolean night;
    private Bitmap scene, frost;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect frame=new Rect();
    private final int[] origin=new int[2];
    private final float density;
    Glass(Context c,boolean dark) {
        super(c);
        night=dark;
        density=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private void glow(Canvas c,float x,float y,float r,int color) {
        p.setShader(new RadialGradient(x,y,r,color,color&0xffffff,Shader.TileMode.CLAMP));
        c.drawRect(x-r,y-r,x+r,y+r,p);
    }
    private void silk(Canvas c,float[] a,int[] colors,float start,float end,int rim) {
        Path wave=new Path();
        wave.moveTo(-50,a[0]);
        wave.cubicTo(a[1],a[2],a[3],a[4],450,a[5]);
        wave.lineTo(450,950);
        wave.lineTo(-50,950);
        wave.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0,start,210,end,colors,null,Shader.TileMode.CLAMP));
        c.drawPath(wave,p);
        p.setStyle(Paint.Style.STROKE);
        for(int i=4;i>0;i--){
            p.setStrokeWidth(i==1?1.1f:i*i*1.6f);
            int alpha=i==1?rim:8;
            p.setShader(new LinearGradient(-35,0,435,0,new int[]{0x00ffffff,alpha<<24|0xffffff,
                    (alpha/3)<<24|0xc3eeff,alpha<<24|0xffffff},new float[]{0,.32f,.62f,1},Shader.TileMode.CLAMP));
            c.drawPath(wave,p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh) {
        if(w<=0||h<=0) return;
        float f=Math.min(1f,Math.min(960f/w,2100f/h));
        int bw=Math.max(1,Math.round(w*f)), bh=Math.max(1,Math.round(h*f));
        scene=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(scene);
        c.scale(bw/400f,bh/870f);
        p.setShader(new LinearGradient(20,-10,370,870,night?
            new int[]{0xff111c42,0xff0a1935,0xff061023,0xff131530}:
            new int[]{0xffe6ecff,0xffd5edff,0xffeff6ff,0xffdce4ff},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,400,870,p);
        glow(c,375,65,284,night?0x9725429a:0xb391adff);
        glow(c,-5,180,270,night?0x90186f99:0x9a91f1ff);
        glow(c,280,411,254,night?0x7f3436ad:0x849b98ff);
        glow(c,-5,700,271,night?0x904933ac:0x8db69afa);
        silk(c,new float[]{213,151,80,254,570,450},night?
            new int[]{0x141eb0ff,0x405bc1ff,0x002876a5}:new int[]{0x1effffff,0x7fffffff,0x0094ddff},
            70,478,night?60:180);
        silk(c,new float[]{615,118,821,173,187,450,250},night?
            new int[]{0x933f72ff,0x373268cc,0x00182060}:new int[]{0x92b5e5ff,0x8ec2eaff,0x005987ff},
            193,689,night?80:203);
        silk(c,new float[]{674,182,663,235,406,450,427},night?
            new int[]{0xb13372dc,0x321f559e,0x00044362}:new int[]{0x8180c4ff,0x54f5feff,0x004292d9},
            429,798,night?88:196);
        glow(c,431,600,237,night?0x852bbde2:0xb696f5ff);
        silk(c,new float[]{539,142,575,231,945,450,733},night?
            new int[]{0x6840399b,0x2d6871ff,0x001a154f}:new int[]{0x6ef9fbff,0x52bbbaff,0x00a28fed},
            554,928,night?65:205);
        glow(c,72,899,240,night?0x551b43aa:0x81d0edff);
        p.setShader(null);
        int delta=Math.max(4,Math.round(density*f*4.5f));
        frost=Bitmap.createScaledBitmap(scene,Math.max(1,bw/delta),Math.max(1,bh/delta),true);
        soften(frost);
        frame.set(0,0,w,h);
    }
    private static void soften(Bitmap b) {
        int w=b.getWidth(),h=b.getHeight();
        int[] src=new int[w*h],dst=new int[w*h];
        b.getPixels(src,0,w,0,0,w,h);
        final int r=3,d=2*r+1;
        for(int pass=0;pass<6;pass++){
            boolean across=(pass&1)==0;
            int width=across?w:h,height=across?h:w,stride=across?1:w;
            for(int y=0;y<height;y++){
                int base=across?y*w:y;
                int red=0,green=0,blue=0;
                for(int x=-r;x<=r;x++){
                    int z=src[base+Math.max(0,Math.min(width-1,x))*stride];
                    red+=z>>16&255; green+=z>>8&255; blue+=z&255;
                }
                for(int x=0;x<width;x++){
                    dst[base+x*stride]=0xff000000|red/d<<16|green/d<<8|blue/d;
                    int plus=src[base+Math.min(width-1,x+r+1)*stride],minus=src[base+Math.max(0,x-r)*stride];
                    red+=(plus>>16&255)-(minus>>16&255);
                    green+=(plus>>8&255)-(minus>>8&255);
                    blue+=(plus&255)-(minus&255);
                }
            }
            int[] tmp=src;src=dst;dst=tmp;
        }
        b.setPixels(src,0,w,0,0,w,h);
    }
    @Override protected void onDraw(Canvas c) {
        if(scene!=null)c.drawBitmap(scene,null,frame,p);
    }

    Drawable surface(View target,float radius,boolean subtle) {
        return new Drawable(){
            final int[] at=new int[2];
            final Paint g=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            final Matrix m=new Matrix();
            final RectF rect=new RectF();
            Shader shine,border;
            Bitmap last;
            BitmapShader background;
            @Override protected void onBoundsChange(Rect b) {
                if(b.isEmpty())return;
                float px=Math.max(1f,density*.85f);
                rect.set(b);
                rect.inset(px/2,px/2);
                shine=new LinearGradient(0,0,b.width()*.57f,b.height(),
                    night?(subtle?new int[]{0x2a97b6ff,0x1d628bc6}:new int[]{0x60496799,0x7020396c,0x7218274a})
                         :(subtle?new int[]{0x6dffffff,0x337488ea}:new int[]{0xc2ffffff,0x86ffffff,0x96f8fcff}),
                    null,Shader.TileMode.CLAMP);
                border=new LinearGradient(0,0,b.width(),b.height(),
                    night?new int[]{0xa7effaff,0x397dbafd,0x18badfff,0x619acbfc}:
                          new int[]{0xffffffff,0xc0ffffff,0x648ebff7,0xddffffff},
                    new float[]{0,.31f,.65f,1},Shader.TileMode.CLAMP);
            }
            @Override public void draw(Canvas c) {
                if(rect.isEmpty())return;
                g.setStyle(Paint.Style.FILL);
                if(frost!=null){
                    if(last!=frost) {
                        last=frost;
                        background=new BitmapShader(frost,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                    }
                    target.getLocationInWindow(at);
                    Glass.this.getLocationInWindow(origin);
                    m.setScale(getWidth()/(float)frost.getWidth(),getHeight()/(float)frost.getHeight());
                    m.postTranslate(origin[0]-at[0],origin[1]-at[1]);
                    background.setLocalMatrix(m);
                    g.setShader(background);
                    c.drawRoundRect(rect,radius,radius,g);
                }
                g.setShader(shine);
                c.drawRoundRect(rect,radius,radius,g);
                g.setStyle(Paint.Style.STROKE);
                g.setStrokeWidth(Math.max(1,density*.9f));
                g.setShader(border);
                c.drawRoundRect(rect,radius,radius,g);
            }
            @Override public void setAlpha(int x) {g.setAlpha(x);}
            @Override public void setColorFilter(ColorFilter f) {g.setColorFilter(f);}
            @Override public int getOpacity() {return PixelFormat.TRANSLUCENT;}
            @Override public void getOutline(Outline o) {o.setRoundRect(getBounds(),radius); o.setAlpha(.32f);}
        };
    }
}
