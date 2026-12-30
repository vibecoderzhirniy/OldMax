package ru.maxold.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Lucide 0.468.0 (ISC and MIT), SVG converted to native Path. See assets/lucide-license.txt. */
final class Lucide {
    static Path path(String name){
        Path p=new Path();
        switch(name){
            case "snow":
                for(int i=0;i<6;i++){
                    double a=i*Math.PI/3;
                    float x=(float)Math.sin(a),y=(float)Math.cos(a);
                    p.moveTo(12,12);p.lineTo(12+10*x,12+10*y);
                    p.moveTo(12+8*x-2*y,12+8*y+2*x);p.lineTo(12+6*x,12+6*y);p.lineTo(12+8*x+2*y,12+8*y-2*x);
                }
                break;
            case "monitor":
                p.addRect(2,4,22,17,Path.Direction.CW);
                p.moveTo(12,17);p.lineTo(12,21);p.moveTo(8,21);p.lineTo(16,21);break;
            case "speaker":
                p.moveTo(3,9);p.lineTo(7,9);p.lineTo(12,5);p.lineTo(12,19);p.lineTo(7,15);p.lineTo(3,15);p.close();
                p.moveTo(16,9);p.quadTo(19,12,16,15);p.moveTo(19,6);p.quadTo(25,12,19,18);break;
            case "mic-off":
                p.addPath(path("mic"));p.moveTo(3,3);p.lineTo(21,21);break;
            case "handset":
                p.moveTo(4,3);p.lineTo(8,3);p.lineTo(10,8);p.lineTo(7.5f,10.5f);
                p.quadTo(9,14,13.5f,16.5f);p.lineTo(16,14);p.lineTo(21,16);
                p.lineTo(21,20);p.quadTo(21,22,17,21);p.quadTo(6,18,3,7);
                p.quadTo(2,3,4,3);p.close();break;
            case "paperclip":
                p.moveTo(13.234f,20.252f); p.lineTo(21,12.3f);
                p.moveTo(16,6); p.lineTo(7.586f,14.586f); p.cubicTo(6.80524f,15.367f,6.80524f,16.633f,7.586f,17.414f); p.cubicTo(8.367f,18.19476f,9.633f,18.19476f,10.414f,17.414f); p.lineTo(18.828f,8.828f); p.cubicTo(20.38953f,7.266f,20.38953f,4.734f,18.828f,3.172f); p.cubicTo(17.266f,1.61047f,14.734f,1.61047f,13.172f,3.172f); p.lineTo(4.757f,11.757f); p.cubicTo(2.41366f,14.10034f,2.41366f,17.89966f,4.757f,20.243f); p.cubicTo(7.10034f,22.58634f,10.89966f,22.58634f,13.243f,20.243f);
                break;
            case "smile":
                p.addCircle(12,12,10,Path.Direction.CW);
                p.moveTo(8,14); p.cubicTo(8,14,9.5f,16,12,16); p.cubicTo(14.5f,16,16,14,16,14);
                p.moveTo(9,9); p.lineTo(9.01f,9);
                p.moveTo(15,9); p.lineTo(15.01f,9);
                break;
            case "camera":
                p.moveTo(14.5f,4); p.lineTo(9.5f,4); p.lineTo(7,7); p.lineTo(4,7); p.cubicTo(2.89543f,7,2,7.89543f,2,9); p.lineTo(2,18); p.cubicTo(2,19.10457f,2.89543f,20,4,20); p.lineTo(20,20); p.cubicTo(21.10457f,20,22,19.10457f,22,18); p.lineTo(22,9); p.cubicTo(22,7.89543f,21.10457f,7,20,7); p.lineTo(17,7); p.lineTo(14.5f,4); p.close();
                p.addCircle(12,13,3,Path.Direction.CW);
                break;
            case "mic":
                p.moveTo(12,2); p.cubicTo(10.34315f,2f,9,3.34315f,9,5f); p.lineTo(9,12); p.cubicTo(9,13.65685f,10.34315f,15,12,15); p.cubicTo(13.65685f,15,15,13.65685f,15,12); p.lineTo(15,5); p.cubicTo(15,3.34315f,13.65685f,2f,12,2f); p.close();
                p.moveTo(19,10); p.lineTo(19,12); p.cubicTo(19f,15.86599f,15.86599f,19f,12f,19f); p.cubicTo(8.13401f,19f,5f,15.86599f,5f,12); p.lineTo(5,10);
                p.moveTo(12,19); p.lineTo(12,22);
                break;
            case "send":
                p.moveTo(14.536f,21.686f); p.cubicTo(14.6138f,21.87991f,14.80398f,22.00499f,15.01284f,21.99964f); p.cubicTo(15.22171f,21.99429f,15.40522f,21.85964f,15.473f,21.662f); p.lineTo(21.973f,2.662f); p.cubicTo(22.03833f,2.48112f,21.99321f,2.27877f,21.85722f,2.14278f); p.cubicTo(21.72123f,2.00679f,21.51888f,1.96167f,21.338f,2.027f); p.lineTo(2.338f,8.527f); p.cubicTo(2.14036f,8.59478f,2.00571f,8.77829f,2.00036f,8.98716f); p.cubicTo(1.99501f,9.19602f,2.12009f,9.3862f,2.314f,9.464f); p.lineTo(10.244f,12.644f); p.cubicTo(10.75057f,12.84681f,11.15227f,13.2478f,11.356f,13.754f); p.lineTo(14.536f,21.686f); p.close();
                p.moveTo(21.854f,2.147f); p.lineTo(10.914f,13.086f);
                break;
            case "pencil":
                p.moveTo(21.174f,6.812f); p.cubicTo(22.27498f,5.7113f,22.2752f,3.92648f,21.1745f,2.8255f); p.cubicTo(20.0738f,1.72452f,18.28898f,1.7243f,17.188f,2.825f); p.lineTo(3.842f,16.174f); p.cubicTo(3.60982f,16.4055f,3.43811f,16.69053f,3.342f,17.004f); p.lineTo(2.021f,21.356f); p.cubicTo(1.96835f,21.5322f,2.01666f,21.72307f,2.1468f,21.853f); p.cubicTo(2.27693f,21.98293f,2.46789f,22.03094f,2.644f,21.978f); p.lineTo(6.997f,20.658f); p.cubicTo(7.31017f,20.56275f,7.59517f,20.39209f,7.827f,20.161f); p.lineTo(21.174f,6.812f); p.close();
                p.moveTo(15,5); p.lineTo(19,9);
                break;
            case "menu":
                p.moveTo(4,12); p.lineTo(20,12);
                p.moveTo(4,6); p.lineTo(20,6);
                p.moveTo(4,18); p.lineTo(20,18);
                break;
            case "plus":
                p.moveTo(5,12); p.lineTo(19,12);
                p.moveTo(12,5); p.lineTo(12,19);
                break;
            case "chevron-left":
                p.moveTo(15,18); p.lineTo(9,12); p.lineTo(15,6);
                break;
            case "chevron-right":
                p.moveTo(9,18); p.lineTo(15,12); p.lineTo(9,6);
                break;
            case "chevron-down":
                p.moveTo(6,9); p.lineTo(12,15); p.lineTo(18,9);
                break;
            case "ellipsis":
                p.addCircle(12,12,1,Path.Direction.CW);
                p.addCircle(19,12,1,Path.Direction.CW);
                p.addCircle(5,12,1,Path.Direction.CW);
                break;
            case "search":
                p.addCircle(11,11,8,Path.Direction.CW);
                p.moveTo(21,21); p.lineTo(16.7f,16.7f);
                break;
            case "x":
                p.moveTo(18,6); p.lineTo(6,18);
                p.moveTo(6,6); p.lineTo(18,18);
                break;
            case "download":
                p.moveTo(21,15); p.lineTo(21,19); p.cubicTo(21,20.10457f,20.10457f,21,19,21); p.lineTo(5,21); p.cubicTo(3.89543f,21,3,20.10457f,3,19); p.lineTo(3,15);
                p.moveTo(7,10); p.lineTo(12,15); p.lineTo(17,10);
                p.moveTo(12,15); p.lineTo(12,3);
                break;
            case "share-2":
                p.addCircle(18,5,3,Path.Direction.CW);
                p.addCircle(6,12,3,Path.Direction.CW);
                p.addCircle(18,19,3,Path.Direction.CW);
                p.moveTo(8.59f,13.51f); p.lineTo(15.42f,17.49f);
                p.moveTo(15.41f,6.51f); p.lineTo(8.59f,10.49f);
                break;
            case "play":
                p.moveTo(6,3); p.lineTo(20,12); p.lineTo(6,21); p.lineTo(6,3); p.close();
                break;
            case "pause":
                p.addRoundRect(new RectF(14,4,18,20),1,1,Path.Direction.CW);
                p.addRoundRect(new RectF(6,4,10,20),1,1,Path.Direction.CW);
                break;
            case "settings":
                p.moveTo(12.22f,2); p.lineTo(11.78f,2); p.cubicTo(10.67543f,2,9.78f,2.89543f,9.78f,4f); p.lineTo(9.78f,4.18f); p.cubicTo(9.77927f,4.8938f,9.39817f,5.5531f,8.78f,5.91f); p.lineTo(8.35f,6.16f); p.cubicTo(7.7312f,6.51727f,6.9688f,6.51727f,6.35f,6.16f); p.lineTo(6.2f,6.08f); p.cubicTo(5.24441f,5.52877f,4.02293f,5.85539f,3.47f,6.81f); p.lineTo(3.25f,7.19f); p.cubicTo(2.69877f,8.14559f,3.02539f,9.36707f,3.98f,9.92f); p.lineTo(4.13f,10.02f); p.cubicTo(4.74509f,10.3751f,5.12571f,11.02978f,5.13f,11.74f); p.lineTo(5.13f,12.25f); p.cubicTo(5.13285f,12.96737f,4.75127f,13.63132f,4.13f,13.99f); p.lineTo(3.98f,14.08f); p.cubicTo(3.02539f,14.63293f,2.69877f,15.85441f,3.25f,16.81f); p.lineTo(3.47f,17.19f); p.cubicTo(4.02293f,18.14461f,5.24441f,18.47123f,6.2f,17.92f); p.lineTo(6.35f,17.84f); p.cubicTo(6.9688f,17.48273f,7.7312f,17.48273f,8.35f,17.84f); p.lineTo(8.78f,18.09f); p.cubicTo(9.39817f,18.4469f,9.77927f,19.1062f,9.78f,19.82f); p.lineTo(9.78f,20); p.cubicTo(9.78f,21.10457f,10.67543f,22,11.78f,22); p.lineTo(12.22f,22); p.cubicTo(13.32457f,22,14.22f,21.10457f,14.22f,20); p.lineTo(14.22f,19.82f); p.cubicTo(14.22073f,19.1062f,14.60183f,18.4469f,15.22f,18.09f); p.lineTo(15.65f,17.84f); p.cubicTo(16.2688f,17.48273f,17.0312f,17.48273f,17.65f,17.84f); p.lineTo(17.8f,17.92f); p.cubicTo(18.75559f,18.47123f,19.97707f,18.14461f,20.53f,17.19f); p.lineTo(20.75f,16.8f); p.cubicTo(21.30123f,15.84441f,20.97461f,14.62293f,20.02f,14.07f); p.lineTo(19.87f,13.99f); p.cubicTo(19.24873f,13.63132f,18.86715f,12.96737f,18.87f,12.25f); p.lineTo(18.87f,11.75f); p.cubicTo(18.86715f,11.03263f,19.24873f,10.36868f,19.87f,10.01f); p.lineTo(20.02f,9.92f); p.cubicTo(20.97461f,9.36707f,21.30123f,8.14559f,20.75f,7.19f); p.lineTo(20.53f,6.81f); p.cubicTo(19.97707f,5.85539f,18.75559f,5.52877f,17.8f,6.08f); p.lineTo(17.65f,6.16f); p.cubicTo(17.0312f,6.51727f,16.2688f,6.51727f,15.65f,6.16f); p.lineTo(15.22f,5.91f); p.cubicTo(14.60183f,5.5531f,14.22073f,4.8938f,14.22f,4.18f); p.lineTo(14.22f,4); p.cubicTo(14.22f,2.89543f,13.32457f,2,12.22f,2); p.close();
                p.addCircle(12,12,3,Path.Direction.CW);
                break;
            case "palette":
                p.addCircle(13.5f,6.5f,0.5f,Path.Direction.CW);
                p.addCircle(17.5f,10.5f,0.5f,Path.Direction.CW);
                p.addCircle(8.5f,7.5f,0.5f,Path.Direction.CW);
                p.addCircle(6.5f,12.5f,0.5f,Path.Direction.CW);
                p.moveTo(12,2); p.cubicTo(6.5f,2,2,6.5f,2,12); p.cubicTo(2,17.5f,6.5f,22,12,22); p.cubicTo(12.926f,22,13.648f,21.254f,13.648f,20.312f); p.cubicTo(13.648f,19.875f,13.468f,19.477f,13.211f,19.187f); p.cubicTo(12.921f,18.898f,12.773f,18.535f,12.773f,18.062f); p.cubicTo(12.76534f,17.61732f,12.93862f,17.18859f,13.2531f,16.8741f); p.cubicTo(13.56759f,16.55962f,13.99632f,16.38634f,14.441f,16.394f); p.lineTo(16.437f,16.394f); p.cubicTo(19.488f,16.394f,21.992f,13.891f,21.992f,10.84f); p.cubicTo(21.965f,6.012f,17.461f,2,12,2); p.close();
                break;
            case "moon":
                p.moveTo(12,3); p.cubicTo(9.51472f,5.48528f,9.51472f,9.51472f,12f,12f); p.cubicTo(14.48528f,14.48528f,18.51472f,14.48528f,21f,12); p.cubicTo(21f,16.97056f,16.97056f,21f,12f,21f); p.cubicTo(7.02944f,21f,3f,16.97056f,3f,12f); p.cubicTo(3f,7.02944f,7.02944f,3f,12f,3f); p.close();
                break;
            case "sun":
                p.addCircle(12,12,4,Path.Direction.CW);
                p.moveTo(12,2); p.lineTo(12,4);
                p.moveTo(12,20); p.lineTo(12,22);
                p.moveTo(4.93f,4.93f); p.lineTo(6.34f,6.34f);
                p.moveTo(17.66f,17.66f); p.lineTo(19.07f,19.07f);
                p.moveTo(2,12); p.lineTo(4,12);
                p.moveTo(20,12); p.lineTo(22,12);
                p.moveTo(6.34f,17.66f); p.lineTo(4.93f,19.07f);
                p.moveTo(19.07f,4.93f); p.lineTo(17.66f,6.34f);
                break;
            case "image":
                p.addRoundRect(new RectF(3,3,21,21),2,2,Path.Direction.CW);
                p.addCircle(9,9,2,Path.Direction.CW);
                p.moveTo(21,15); p.lineTo(17.914f,11.914f); p.cubicTo(17.133f,11.13324f,15.867f,11.13324f,15.086f,11.914f); p.lineTo(6,21);
                break;
            case "clock":
                p.addCircle(12,12,10,Path.Direction.CW);
                p.moveTo(12,6); p.lineTo(12,12); p.lineTo(16,14);
                break;
            case "bell":
                p.moveTo(10.268f,21); p.cubicTo(10.62528f,21.61875f,11.28551f,21.99991f,12,21.99991f); p.cubicTo(12.71449f,21.99991f,13.37472f,21.61875f,13.732f,21);
                p.moveTo(3.262f,15.326f); p.cubicTo(2.99509f,15.61855f,2.92596f,16.04104f,3.08571f,16.4034f); p.cubicTo(3.24546f,16.76576f,3.60399f,16.99971f,4f,17); p.lineTo(20,17); p.cubicTo(20.39596f,17.00014f,20.75472f,16.76664f,20.91489f,16.40451f); p.cubicTo(21.07506f,16.04239f,21.00648f,15.61987f,20.74f,15.327f); p.cubicTo(19.41f,13.956f,18,12.499f,18,8); p.cubicTo(18,4.68629f,15.31371f,2,12,2f); p.cubicTo(8.68629f,2f,6,4.68629f,6,8f); p.cubicTo(6,12.499f,4.589f,13.956f,3.262f,15.326f);
                break;
            case "log-out":
                p.moveTo(9,21); p.lineTo(5,21); p.cubicTo(3.89543f,21,3,20.10457f,3,19); p.lineTo(3,5); p.cubicTo(3,3.89543f,3.89543f,3,5,3); p.lineTo(9,3);
                p.moveTo(16,17); p.lineTo(21,12); p.lineTo(16,7);
                p.moveTo(21,12); p.lineTo(9,12);
                break;
            case "database":
                p.addOval(new RectF(3,2,21,8),Path.Direction.CW);
                p.moveTo(3,5); p.lineTo(3,19); p.cubicTo(3f,20.65685f,7.02944f,22f,12,22f); p.cubicTo(16.97056f,22f,21f,20.65685f,21f,19); p.lineTo(21,5);
                p.moveTo(3,12); p.cubicTo(3f,13.65685f,7.02944f,15f,12,15f); p.cubicTo(16.97056f,15f,21f,13.65685f,21f,12);
                break;
            case "wifi-off":
                p.moveTo(12,20); p.lineTo(12.01f,20);
                p.moveTo(8.5f,16.429f); p.cubicTo(10.44422f,14.52329f,13.55578f,14.52329f,15.5f,16.429f);
                p.moveTo(5,12.859f); p.cubicTo(6.41803f,11.46891f,8.21781f,10.53246f,10.17f,10.169f);
                p.moveTo(19,12.859f); p.cubicTo(18.39788f,12.26875f,17.72353f,11.75702f,16.993f,11.336f);
                p.moveTo(2,8.82f); p.cubicTo(3.2366f,7.71408f,4.64809f,6.82095f,6.177f,6.177f);
                p.moveTo(22,8.82f); p.cubicTo(18.91717f,6.06277f,14.83268f,4.70079f,10.712f,5.056f);
                p.moveTo(2,2); p.lineTo(22,22);
                break;
            case "archive":
                p.addRoundRect(new RectF(2,3,22,8),1,1,Path.Direction.CW);
                p.moveTo(4,8); p.lineTo(4,19); p.cubicTo(4,20.10457f,4.89543f,21,6,21); p.lineTo(18,21); p.cubicTo(19.10457f,21,20,20.10457f,20,19); p.lineTo(20,8);
                p.moveTo(10,12); p.lineTo(14,12);
                break;
            case "bookmark":
                p.moveTo(19,21); p.lineTo(12,17); p.lineTo(5,21); p.lineTo(5,5); p.cubicTo(5,3.89543f,5.89543f,3,7,3); p.lineTo(17,3); p.cubicTo(18.10457f,3,19,3.89543f,19,5); p.lineTo(19,21); p.close();
                break;
            case "users":
                p.moveTo(16,21); p.lineTo(16,19); p.cubicTo(16,16.79086f,14.20914f,15,12,15); p.lineTo(6,15); p.cubicTo(3.79086f,15,2f,16.79086f,2,19); p.lineTo(2,21);
                p.addCircle(9,7,4,Path.Direction.CW);
                p.moveTo(22,21); p.lineTo(22,19); p.cubicTo(21.99864f,17.17712f,20.765f,15.58572f,19,15.13f);
                p.moveTo(16,3.13f); p.cubicTo(17.76991f,3.58317f,19.00784f,5.17799f,19.00784f,7.005f); p.cubicTo(19.00784f,8.83201f,17.76991f,10.42683f,16,10.88f);
                break;
            case "message-circle":
                p.moveTo(7.9f,20); p.cubicTo(11.84315f,22.02275f,16.67196f,20.87393f,19.28175f,17.29218f); p.cubicTo(21.89154f,13.71043f,21.50549f,8.76188f,18.37181f,5.62819f); p.cubicTo(15.23812f,2.49451f,10.28957f,2.10846f,6.70782f,4.71825f); p.cubicTo(3.12607f,7.32804f,1.97725f,12.15685f,4f,16.1f); p.lineTo(2,22); p.lineTo(7.9f,20); p.close();
                break;
            case "layers":
                p.moveTo(12.83f,2.18f); p.cubicTo(12.30279f,1.93952f,11.69721f,1.93952f,11.17f,2.18f); p.lineTo(2.6f,6.08f); p.cubicTo(2.23743f,6.23987f,2.00345f,6.59875f,2.00345f,6.995f); p.cubicTo(2.00345f,7.39125f,2.23743f,7.75013f,2.6f,7.91f); p.lineTo(11.18f,11.82f); p.cubicTo(11.70721f,12.06048f,12.31279f,12.06048f,12.84f,11.82f); p.lineTo(21.42f,7.92f); p.cubicTo(21.78257f,7.76013f,22.01655f,7.40125f,22.01655f,7.005f); p.cubicTo(22.01655f,6.60875f,21.78257f,6.24987f,21.42f,6.09f); p.lineTo(12.83f,2.18f); p.close();
                p.moveTo(2,12); p.cubicTo(1.99903f,12.39057f,2.22555f,12.74596f,2.58f,12.91f); p.lineTo(11.18f,16.82f); p.cubicTo(11.70437f,17.05745f,12.30563f,17.05745f,12.83f,16.82f); p.lineTo(21.41f,12.92f); p.cubicTo(21.77168f,12.75743f,22.00313f,12.39652f,22,12);
                p.moveTo(2,17); p.cubicTo(1.99903f,17.39057f,2.22555f,17.74596f,2.58f,17.91f); p.lineTo(11.18f,21.82f); p.cubicTo(11.70437f,22.05745f,12.30563f,22.05745f,12.83f,21.82f); p.lineTo(21.41f,17.92f); p.cubicTo(21.77168f,17.75743f,22.00313f,17.39652f,22,17);
                break;
            case "sliders-horizontal":
                p.moveTo(21,4); p.lineTo(14,4);
                p.moveTo(10,4); p.lineTo(3,4);
                p.moveTo(21,12); p.lineTo(12,12);
                p.moveTo(8,12); p.lineTo(3,12);
                p.moveTo(21,20); p.lineTo(16,20);
                p.moveTo(12,20); p.lineTo(3,20);
                p.moveTo(14,2); p.lineTo(14,6);
                p.moveTo(8,10); p.lineTo(8,14);
                p.moveTo(16,18); p.lineTo(16,22);
                break;
            case "gauge":
                p.moveTo(12,14); p.lineTo(16,10);
                p.moveTo(3.34f,19); p.cubicTo(0.91325f,14.79725f,1.85438f,9.45878f,5.57199f,6.33922f); p.cubicTo(9.2896f,3.21967f,14.7104f,3.21967f,18.42801f,6.33922f); p.cubicTo(22.14562f,9.45878f,23.08675f,14.79725f,20.66f,19);
                break;
            case "history":
                p.moveTo(3,12); p.cubicTo(3f,16.97056f,7.02944f,21f,12,21f); p.cubicTo(16.97056f,21f,21f,16.97056f,21f,12); p.cubicTo(21f,7.02944f,16.97056f,3,12,3f); p.cubicTo(9.48395f,3.00947f,7.06897f,3.99122f,5.26f,5.74f); p.lineTo(3,8);
                p.moveTo(3,3); p.lineTo(3,8); p.lineTo(8,8);
                p.moveTo(12,7); p.lineTo(12,12); p.lineTo(16,14);
                break;
            case "file-text":
                p.moveTo(15,2); p.lineTo(6,2); p.cubicTo(4.89543f,2,4,2.89543f,4,4f); p.lineTo(4,20); p.cubicTo(4,21.10457f,4.89543f,22,6,22); p.lineTo(18,22); p.cubicTo(19.10457f,22,20,21.10457f,20,20); p.lineTo(20,7); p.lineTo(15,2); p.close();
                p.moveTo(14,2); p.lineTo(14,6); p.cubicTo(14,7.10457f,14.89543f,8,16,8); p.lineTo(20,8);
                p.moveTo(10,9); p.lineTo(8,9);
                p.moveTo(16,13); p.lineTo(8,13);
                p.moveTo(16,17); p.lineTo(8,17);
                break;
            case "circle-help":
                p.addCircle(12,12,10,Path.Direction.CW);
                p.moveTo(9.09f,9); p.cubicTo(9.57544f,7.62004f,10.98538f,6.79141f,12.42718f,7.03871f); p.cubicTo(13.86897f,7.28602f,14.92218f,8.53715f,14.92f,10); p.cubicTo(14.92f,12,11.92f,13,11.92f,13);
                p.moveTo(12,17); p.lineTo(12.01f,17);
                break;
            case "smartphone":
                p.addRoundRect(new RectF(5,2,19,22),2,2,Path.Direction.CW);
                p.moveTo(12,18); p.lineTo(12.01f,18);
                break;
            case "contact":
                p.moveTo(16,2); p.lineTo(16,4);
                p.moveTo(7,22); p.lineTo(7,20); p.cubicTo(7,18.89543f,7.89543f,18,9,18); p.lineTo(15,18); p.cubicTo(16.10457f,18,17,18.89543f,17,20); p.lineTo(17,22);
                p.moveTo(8,2); p.lineTo(8,4);
                p.addCircle(12,11,3,Path.Direction.CW);
                p.addRoundRect(new RectF(3,4,21,22),2,2,Path.Direction.CW);
                break;
            case "square-pen":
                p.moveTo(12,3); p.lineTo(5,3); p.cubicTo(3.89543f,3,3,3.89543f,3,5); p.lineTo(3,19); p.cubicTo(3,20.10457f,3.89543f,21,5,21); p.lineTo(19,21); p.cubicTo(20.10457f,21,21,20.10457f,21,19); p.lineTo(21,12);
                p.moveTo(18.375f,2.625f); p.cubicTo(19.20343f,1.79657f,20.54657f,1.79657f,21.375f,2.625f); p.cubicTo(22.20343f,3.45343f,22.20343f,4.79657f,21.375f,5.625f); p.lineTo(12.362f,14.639f); p.cubicTo(12.12455f,14.87625f,11.83121f,15.04991f,11.509f,15.144f); p.lineTo(8.636f,15.984f); p.cubicTo(8.46074f,16.03512f,8.27154f,15.98665f,8.14245f,15.85755f); p.cubicTo(8.01335f,15.72846f,7.96488f,15.53926f,8.016f,15.364f); p.lineTo(8.856f,12.491f); p.cubicTo(8.95053f,12.16905f,9.12453f,11.87606f,9.362f,11.639f); p.lineTo(18.375f,2.625f); p.close();
                break;
            case "folder":
                p.moveTo(20,20); p.cubicTo(21.10457f,20,22,19.10457f,22,18); p.lineTo(22,8); p.cubicTo(22,6.89543f,21.10457f,6,20,6); p.lineTo(12.1f,6); p.cubicTo(11.42033f,6.00666f,10.7838f,5.66768f,10.41f,5.1f); p.lineTo(9.6f,3.9f); p.cubicTo(9.23008f,3.33828f,8.60259f,3.00011f,7.93f,3f); p.lineTo(4,3); p.cubicTo(2.89543f,3,2,3.89543f,2,5); p.lineTo(2,18); p.cubicTo(2,19.10457f,2.89543f,20,4,20); p.lineTo(20,20); p.close();
                break;
            case "inbox":
                p.moveTo(22,12); p.lineTo(16,12); p.lineTo(14,15); p.lineTo(10,15); p.lineTo(8,12); p.lineTo(2,12);
                p.moveTo(5.45f,5.11f); p.lineTo(2,12); p.lineTo(2,18); p.cubicTo(2,19.10457f,2.89543f,20,4,20); p.lineTo(20,20); p.cubicTo(21.10457f,20,22,19.10457f,22,18); p.lineTo(22,12); p.lineTo(18.55f,5.11f); p.cubicTo(18.21227f,4.43034f,17.51894f,4.0004f,16.76f,4); p.lineTo(7.24f,4); p.cubicTo(6.48106f,4.0004f,5.78773f,4.43034f,5.45f,5.11f); p.close();
                break;
            case "panel-left":
                p.addRoundRect(new RectF(3,3,21,21),2,2,Path.Direction.CW);
                p.moveTo(9,3); p.lineTo(9,21);
                break;
            case "check":
                p.moveTo(20,6); p.lineTo(9,17); p.lineTo(4,12);
                break;
            case "arrow-left":
                p.moveTo(12,19); p.lineTo(5,12); p.lineTo(12,5);
                p.moveTo(19,12); p.lineTo(5,12);
                break;
            case "arrow-right":
                p.moveTo(5,12); p.lineTo(19,12);
                p.moveTo(12,5); p.lineTo(19,12); p.lineTo(12,19);
                break;
            case "video":
                p.moveTo(16,13); p.lineTo(21.223f,16.482f); p.cubicTo(21.37641f,16.58409f,21.57354f,16.59352f,21.736f,16.50654f); p.cubicTo(21.89846f,16.41956f,21.9999f,16.25028f,22,16.066f); p.lineTo(22,7.87f); p.cubicTo(22.00005f,7.69093f,21.90434f,7.5255f,21.74906f,7.4363f); p.cubicTo(21.59379f,7.3471f,21.40267f,7.34775f,21.248f,7.438f); p.lineTo(16,10.5f);
                p.addRoundRect(new RectF(2,6,16,18),2,2,Path.Direction.CW);
                break;
            case "check-check":
                p.moveTo(18,6); p.lineTo(7,17); p.lineTo(2,12);
                p.moveTo(22,10); p.lineTo(14.5f,17.5f); p.lineTo(13,16);
                break;
            case "music":
                p.moveTo(9,18); p.lineTo(9,5); p.lineTo(21,3); p.lineTo(21,16);
                p.addCircle(6,18,3,Path.Direction.CW);
                p.addCircle(18,16,3,Path.Direction.CW);
                break;
            case "volume-2":
                p.moveTo(11,4.702f); p.cubicTo(10.99959f,4.41717f,10.82783f,4.16057f,10.56465f,4.05163f); p.cubicTo(10.30148f,3.94268f,9.99861f,4.0028f,9.797f,4.204f); p.lineTo(6.413f,7.587f); p.cubicTo(6.14921f,7.85237f,5.79017f,8.0011f,5.416f,8f); p.lineTo(3,8); p.cubicTo(2.44772f,8,2,8.44772f,2,9); p.lineTo(2,15); p.cubicTo(2,15.55228f,2.44772f,16,3,16); p.lineTo(5.416f,16); p.cubicTo(5.79017f,15.9989f,6.14921f,16.14763f,6.413f,16.413f); p.lineTo(9.796f,19.797f); p.cubicTo(9.99765f,19.99904f,10.30123f,20.05955f,10.56492f,19.95026f); p.cubicTo(10.82862f,19.84097f,11.0004f,19.58345f,11,19.298f); p.lineTo(11,4.702f); p.close();
                p.moveTo(16,9); p.cubicTo(17.33333f,10.77778f,17.33333f,13.22222f,16,15);
                p.moveTo(19.364f,18.364f); p.cubicTo(22.87877f,14.84927f,22.87877f,9.15073f,19.364f,5.636f);
                break;
            case "volume-x":
                p.moveTo(11,4.702f); p.cubicTo(10.99959f,4.41717f,10.82783f,4.16057f,10.56465f,4.05163f); p.cubicTo(10.30148f,3.94268f,9.99861f,4.0028f,9.797f,4.204f); p.lineTo(6.413f,7.587f); p.cubicTo(6.14921f,7.85237f,5.79017f,8.0011f,5.416f,8f); p.lineTo(3,8); p.cubicTo(2.44772f,8,2,8.44772f,2,9); p.lineTo(2,15); p.cubicTo(2,15.55228f,2.44772f,16,3,16); p.lineTo(5.416f,16); p.cubicTo(5.79017f,15.9989f,6.14921f,16.14763f,6.413f,16.413f); p.lineTo(9.796f,19.797f); p.cubicTo(9.99765f,19.99904f,10.30123f,20.05955f,10.56492f,19.95026f); p.cubicTo(10.82862f,19.84097f,11.0004f,19.58345f,11,19.298f); p.lineTo(11,4.702f); p.close();
                p.moveTo(22,9); p.lineTo(16,15);
                p.moveTo(16,9); p.lineTo(22,15);
                break;
            default: p.addCircle(12,12,8,Path.Direction.CW);break;
        }
        return p;
    }

    static Drawable icon(Context context,String name,int color,int dp){
        final Path path=path(name);final int size=Skin.dp(context,dp);
        Drawable drawable=new Flat.Plain(){
            public int getIntrinsicWidth(){return size;}
            public int getIntrinsicHeight(){return size;}
            public void draw(Canvas c){drawPath(c,path,p,getBounds().exactCenterX(),getBounds().exactCenterY(),Math.min(getBounds().width(),getBounds().height())/24f,color);}
        };
        drawable.setBounds(0,0,size,size);return drawable;
    }
    static void drawPath(Canvas c,Path path,Paint paint,float x,float y,float scale,int color){
        c.save();c.translate(x,y);c.scale(scale,scale);c.translate(-12,-12);paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.9f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);c.drawPath(path,paint);c.restore();
    }
}
