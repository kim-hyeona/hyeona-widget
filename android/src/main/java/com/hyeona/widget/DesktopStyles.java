package com.hyeona.widget;
final class DesktopStyles {
 static String apply(android.content.Context c,String html)throws java.io.IOException{
  String css=new String(read(c,"dashboard.css"),"UTF-8");
  for(String name:new String[]{"objects.webp","iced-americano.png"}){
   String path="assets/"+name;
   css=css.replace(path,"data:image/"+name.substring(name.lastIndexOf('.')+1)+";base64,"+android.util.Base64.encodeToString(read(c,path),android.util.Base64.NO_WRAP));
  }
  return html.replace("<link rel=\"stylesheet\" href=\"dashboard.css\">","<style>"+css+"</style>");
 }
 static byte[] read(android.content.Context c,String file)throws java.io.IOException{
 try(java.io.InputStream in=c.getAssets().open(file);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
  byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();
 }}
}