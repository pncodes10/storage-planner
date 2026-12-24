package com.storageplanner.core;
import java.io.*; import java.nio.file.*; import java.util.*; import java.awt.image.*; import javax.imageio.ImageIO;
import com.storageplanner.test.*;
/** Every face the app's own finder sees on a bigger copy: score, eye distance and place, as shares of the picture. */
public final class Faces2 { public static void main(String[] a) throws Exception { JvmPlatform pf=new JvmPlatform("/tmp");
  try(PrintWriter o=new PrintWriter(a[1],"UTF-8")){ for(int i=2;i<a.length;i++){ int edge=Integer.parseInt(a[i]);
   File[] l=new File(a[0]).listFiles((d,n)->n.endsWith(".view.jpg")); for(File f:l){ BufferedImage im=ImageIO.read(f); int w=im.getWidth(),h=im.getHeight(); int[] px=im.getRGB(0,0,w,h,null,0,w);
    float[] r=Faces.detect(NetGetter.get(),px,w,h,edge); StringBuilder b=new StringBuilder(); double L=Math.max(w,h);
    for(int k=0;k+Faces.F-1<r.length;k+=Faces.F) b.append(b.length()==0?"":",").append(String.format(Locale.US,"[%.2f,%.4f,%.2f,%.2f]",r[k+3],r[k+2]/L,r[k]/w,r[k+1]/h));
    o.println("{\"id\":\""+f.getName().replace(".view.jpg","")+"\",\"edge\":"+edge+",\"f\":["+b+"]}"); } } } } }
