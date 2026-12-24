package com.storageplanner.core;
import java.io.*; import java.nio.file.*; import java.util.*; import java.awt.*; import java.awt.image.*; import javax.imageio.ImageIO; import java.util.regex.*;
import com.storageplanner.test.*;
/** Runs the app's own measuring, text rules and v2 sorting on each picture; prints one JSON line with everything the ways to compare need. */
public final class Probe {
  static int[] load(File f,int w0,int h0,int edge,int[] d) throws Exception { BufferedImage im=ImageIO.read(f); double s=Math.min(1.0,(double)edge/Math.max(w0,h0));
    int w=Math.max(1,(int)Math.round(w0*s)),h=Math.max(1,(int)Math.round(h0*s)); BufferedImage o=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB); Graphics2D g=o.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(im,0,0,w,h,null); g.dispose(); d[0]=w0;d[1]=h0;d[2]=w;d[3]=h; return o.getRGB(0,0,w,h,null,0,w); }
  static String s(String x){ return x==null?"null":"\""+x.replace("\\","\\\\").replace("\"","'")+"\""; }
  static TextRules.Words words(File f) throws Exception { return f.exists()?TextRules.parseJson(new String(Files.readAllBytes(f.toPath()),"UTF-8")):new TextRules.Words(); }
  public static void main(String[] a) throws Exception {
    final String W=a[0]; long now=Long.parseLong(a[2]); int mod=Integer.parseInt(a[4]),kk=Integer.parseInt(a[5]); int n=0;
    try(PrintWriter out=new PrintWriter(a[3],"UTF-8")) { for(String line: Files.readAllLines(Paths.get(a[1]))) { if(n++%mod!=kk) continue;
      String[] c=line.split("\t"); final String b=W+"/"+c[0]; String rel=c[1],area=c[2]; if(!new File(b+".view.jpg").exists()) continue;
      Matcher m=Pattern.compile("\\d+").matcher(new String(Files.readAllBytes(Paths.get(b+".prep.json")))); m.find(); final int w0=Integer.parseInt(m.group()); m.find(); final int h0=Integer.parseInt(m.group());
      JvmPlatform pf=new JvmPlatform("/tmp"){ @Override public int[] argb(String p,int e,int[] d){ try{ return load(new File(b+".view.jpg"),w0,h0,e,d);}catch(Exception x){return null;} } };
      FileItem f=new FileItem(rel,b,Long.parseLong(c[3]),now); f.area=area; f.type="jpeg"; f.width=w0; f.height=h0;
      int[] d=new int[4]; int[] px=pf.argb(b,Sorter.EDGE,d); Sorter.Prep p=Sorter.measure(pf,f,px,d); ImageSignals.S s=p.s; boolean chat=area.startsWith("wa_"), ph=s.colorful>=15&&s.flat<0.5;
      boolean read=PhotoCategory.worthReading(f,s); TextRules.Words wd=words(new File(b+".ocr.json"));
      TextRules.Verdict v=TextRules.classify(wd,p.aspect,ph,PhotoCategory.isScreenshot(f),chat,now);
      if(v.kind==null&&chat&&ph){ TextRules.Verdict v2=TextRules.classify(words(new File(b+".ocr360.json")),p.aspect,true,false,true,now); if("greeting".equals(v2.kind)) v=v2; }
      PhotoCategory.Result blind=PhotoCategory.classify(f,s,f.code,null,f.faces), r=read?PhotoCategory.classify(f,s,f.code,v,f.faces):blind, noacc=PhotoCategory.classify(f,null,f.code,null,f.faces);
      out.println("{\"id\":"+s(c[0])+",\"area\":"+s(area)+",\"read\":"+read+",\"v2\":"+s(r.category)+",\"v2why\":"+s(r.why)+",\"v2blind\":"+s(blind.category)+",\"noacc\":"+s(noacc.category)+",\"tkind\":"+s(v.kind)+",\"good\":"+v.goodWords
        +",\"date\":"+r.date+",\"faces\":"+f.faces+",\"unsure\":"+f.facesUnsure+",\"acc\":"+PhotoCategory.accidental(s)+",\"code\":"+(f.code!=null)+",\"flat\":"+s.flat+",\"color\":"+s.colorful+"}"); } } } }
