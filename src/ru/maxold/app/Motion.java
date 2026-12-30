package ru.maxold.app;

import android.view.View;
import android.view.animation.*;

/** View Animation API без снимков экрана и аппаратных слоёв. */
final class Motion {
    static final String[] LABELS = {"Выключены", "Лёгкие", "Плавные"};
    private static final int SELF = Animation.RELATIVE_TO_SELF;

    static void drawer(android.app.Dialog dialog,int level){
        if(dialog.getWindow()!=null)dialog.getWindow().setWindowAnimations(level==2?R.style.OldMaxDrawerMotion:level==1?R.style.OldMaxDrawerLite:0);
    }
    static void dialog(android.app.Dialog dialog,android.content.Context context){
        if(!(context instanceof MainActivity)||dialog.getWindow()==null)return;
        int level=((MainActivity)context).motion();dialog.getWindow().setWindowAnimations(level==2?R.style.OldMaxDialogMotion:level==1?R.style.OldMaxDialogLite:0);
    }
    static void reveal(View view,int level){
        if(view==null||level==0)return;AnimationSet set=new AnimationSet(true);
        set.addAnimation(new AlphaAnimation(.55f,1));set.addAnimation(new TranslateAnimation(0,0,Skin.dp(view.getContext(),level==1?5:12),0));
        set.setDuration(level==1?115:215);set.setInterpolator(new DecelerateInterpolator(1.7f));view.startAnimation(set);
    }
    static void hide(View view,int level,Runnable end){
        if(level==0){end.run();return;}AnimationSet set=new AnimationSet(true);set.addAnimation(new AlphaAnimation(1,.2f));set.addAnimation(new TranslateAnimation(0,0,0,-Skin.dp(view.getContext(),level==1?4:10)));set.setDuration(level==1?90:180);set.setInterpolator(new AccelerateInterpolator());
        set.setAnimationListener(new Animation.AnimationListener(){public void onAnimationStart(Animation a){}public void onAnimationRepeat(Animation a){}public void onAnimationEnd(Animation a){view.post(end);}});view.startAnimation(set);
    }

    static void screen(View view, int level, int direction, boolean chat) {
        if (level == 0) return;
        if(Skin.metro){
            AnimationSet slide=new AnimationSet(false);
            TranslateAnimation travel=new TranslateAnimation(SELF,direction*(level==1?.12f:.52f),SELF,0,SELF,0,SELF,0);
            travel.setInterpolator(new DecelerateInterpolator(2));
            travel.setDuration(level==1?150:310);
            slide.addAnimation(travel);
            view.startAnimation(slide);
            return;
        }
        boolean lite = level == 1;
        float distance = direction * (lite ? .09f : chat ? .56f : .23f);
        AnimationSet set = new AnimationSet(true);
        set.addAnimation(new TranslateAnimation(SELF,distance,SELF,0,SELF,0,SELF,0));
        if(!lite)set.addAnimation(new AlphaAnimation(.78f,1));
        if (!lite) set.addAnimation(new ScaleAnimation(.96f,1,.96f,1,SELF,direction > 0 ? 1f : 0f,SELF,.46f));
        set.setDuration(lite ? 125 : chat ? 265 : 215);
        set.setInterpolator(new DecelerateInterpolator(lite ? 1f : 1.65f));
        view.startAnimation(set);
    }

    static void lift(View view, int level, boolean right) {
        if (level == 0 || view == null) return;
        if(Skin.metro){
            TranslateAnimation fly=new TranslateAnimation(SELF,right?.24f:-.24f,SELF,0,SELF,.42f,SELF,0);
            fly.setDuration(level==1?120:230);
            fly.setInterpolator(new DecelerateInterpolator(2));
            view.startAnimation(fly);
            return;
        }
        AnimationSet set = new AnimationSet(true);
        set.addAnimation(new TranslateAnimation(0,0,Skin.dp(view.getContext(),level == 1 ? 7 : 18),0));
        if (level == 2) {
            set.addAnimation(new ScaleAnimation(.88f,1,.90f,1,SELF,right ? .9f : .1f,SELF,1));
            set.setInterpolator(new OvershootInterpolator(.85f));
        } else set.setInterpolator(new DecelerateInterpolator());
        set.setDuration(level == 1 ? 110 : 235);
        view.startAnimation(set);
    }

    static void tab(View v, int level) {
        if (level != 2) return;
        Animation a = new ScaleAnimation(.84f,1,.85f,1,SELF,.5f,SELF,.5f);
        a.setDuration(230);
        a.setInterpolator(new OvershootInterpolator(1.65f));
        v.startAnimation(a);
    }
}
