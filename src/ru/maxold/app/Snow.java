package ru.maxold.app;

import android.graphics.*;
import android.os.*;
import android.view.View;

/** One non-interactive layer, no bitmap or per-frame allocations. */
final class Snow extends View {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final boolean slow;
    private final float[] drift=new float[64];
    private long start;
    Snow(MainActivity context){
        super(context);
        slow=Build.VERSION.SDK_INT<16||Micro.on(context,"lowMemory");
        density=getResources().getDisplayMetrics().density;
        for(int i=0;i<64;i++)drift[i]=(float)Math.sin(i*Math.PI/32)*density*9;
        setFocusable(false);
        setClickable(false);
    }
    protected void onDraw(Canvas canvas){
        if(!hasWindowFocus()||getWindowVisibility()!=VISIBLE)return;
        long ms=SystemClock.uptimeMillis();
        if(start==0)start=ms;
        int w=getWidth(),h=getHeight();
        if(w==0||h==0)return;
        int count=slow?22:48;
        int time=(int)((ms-start)%3600000);
        brush.setColor(Skin.dark?0xffeffaff:0xff669cd6);
        for(int i=0;i<count;i++){
            int layer=i%3;
            float x=w*((i*137+59)%509)/509f+drift[(time/(80+layer*11)+i*13)&63];
            float y=(h*((i*113+31)%433)/433f+time*density*(.017f+.009f*layer))%(h+16*density)-8*density;
            float r=density*(.9f+layer*.47f);
            brush.setAlpha((Skin.dark?72:52)+layer*24);
            if(i%6!=2)canvas.drawCircle(x,y,r,brush);
            else{
                brush.setStrokeWidth(density);
                canvas.drawLine(x,y-2*r,x,y+2*r,brush);
                canvas.drawLine(x-1.73f*r,y-r,x+1.73f*r,y+r,brush);
                canvas.drawLine(x-1.73f*r,y+r,x+1.73f*r,y-r,brush);
            }
        }
        postInvalidateDelayed(slow?90:42);
    }
    public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)invalidate();
    }
}
