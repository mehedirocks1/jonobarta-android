package com.jonobarta.app;
import java.util.*;
import java.util.regex.*;

/** Minimal HTML tree parser for article bodies (pure Java, unit-testable).
 *  WordPress content is well-formed enough for this: block tags, inline
 *  formatting, lists, figures, tables, quotes. Entities are decoded. */
public class ArticleHtml{
 public static class Node{
  public String tag=""; public String text="";
  public Map<String,String> attrs=new HashMap<>();
  public List<Node> children=new ArrayList<>();
  public Node parent;
  public String attr(String k){String v=attrs.get(k);return v==null?"":v;}
  public boolean isText(){return tag.isEmpty();}
  public String plainText(){
   if(isText())return text;
   StringBuilder b=new StringBuilder();
   for(Node c:children){String t=c.plainText();
    if(b.length()>0&&t.length()>0&&!Character.isWhitespace(b.charAt(b.length()-1))
       &&!Character.isWhitespace(t.charAt(0)))b.append(' ');
    b.append(t);}
   return b.toString().replaceAll("\\s+"," ").trim();}
 }
 static final Set<String> VOID=new HashSet<>(Arrays.asList(
  "img","br","hr","meta","input","source","wbr","col"));
 static final Pattern TAG=Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>");
 static final Pattern ATTR=Pattern.compile(
  "([a-zA-Z-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

 public static Node parse(String html){
  Node root=new Node();root.tag="root";
  if(html==null)return root;
  String s=html.replaceAll("(?is)<!--.*?-->","")
   .replaceAll("(?is)<script[^>]*>.*?</script>","")
   .replaceAll("(?is)<style[^>]*>.*?</style>","");
  Node cur=root;int pos=0;Matcher m=TAG.matcher(s);
  while(m.find()){
   if(m.start()>pos)addText(cur,s.substring(pos,m.start()));
   pos=m.end();
   boolean close="/".equals(m.group(1));
   String tag=m.group(2).toLowerCase(Locale.US);
   String rawAttrs=m.group(3)==null?"":m.group(3);
   if(close){
    Node n=cur;
    while(n!=root&&!n.tag.equals(tag))n=n.parent;
    if(n!=root&&n.parent!=null)cur=n.parent;
    continue;
   }
   // Implicit closes: <li>one<li>two, <p>one<p>two, table cells/rows.
   if((tag.equals("li")&&cur.tag.equals("li"))
     ||(tag.equals("p")&&cur.tag.equals("p"))
     ||((tag.equals("td")||tag.equals("th"))
        &&(cur.tag.equals("td")||cur.tag.equals("th")))
     ||(tag.equals("tr")&&cur.tag.equals("tr")))
    cur=cur.parent;
   if(tag.equals("tr"))while(cur.tag.equals("td")||cur.tag.equals("th"))cur=cur.parent;
   Node n=new Node();n.tag=tag;n.parent=cur;
   Matcher am=ATTR.matcher(rawAttrs);
   while(am.find()){
    String v=am.group(2)!=null?am.group(2):am.group(3)!=null?am.group(3):am.group(4);
    n.attrs.put(am.group(1).toLowerCase(Locale.US),decode(v==null?"":v));}
   cur.children.add(n);
   boolean selfClose=rawAttrs.trim().endsWith("/")||VOID.contains(tag);
   if(!selfClose)cur=n;
  }
  if(pos<s.length())addText(cur,s.substring(pos));
  return root;
 }
 static void addText(Node parent,String raw){
  if(raw.isEmpty())return;
  Node t=new Node();t.text=decode(raw);t.parent=parent;parent.children.add(t);
 }
 public static String decode(String s){
  if(s==null)return "";
  StringBuilder b=new StringBuilder();int i=0;
  while(i<s.length()){
   char c=s.charAt(i);
   if(c=='&'){
    int semi=s.indexOf(';',i);
    if(semi>i&&semi-i<=10){
     String e=s.substring(i+1,semi);
     String rep=null;
     switch(e){
      case "amp":rep="&";break;case "lt":rep="<";break;case "gt":rep=">";break;
      case "quot":rep="\"";break;case "apos":case "#39":case "#039":rep="'";break;
      case "nbsp":rep=" ";break;case "mdash":rep="\u2014";break;
      case "ndash":rep="\u2013";break;case "hellip":rep="\u2026";break;
      case "lsquo":rep="\u2018";break;case "rsquo":rep="\u2019";break;
      case "ldquo":rep="\u201C";break;case "rdquo":rep="\u201D";break;
      case "middot":rep="\u00B7";break;case "copy":rep="\u00A9";break;
      default:
       try{
        if(e.startsWith("#x")||e.startsWith("#X"))
         rep=String.valueOf((char)Integer.parseInt(e.substring(2),16));
        else if(e.startsWith("#"))
         rep=String.valueOf((char)Integer.parseInt(e.substring(1)));
       }catch(Exception ignored){}
     }
     if(rep!=null){b.append(rep);i=semi+1;continue;}
    }
   }
   b.append(c);i++;
  }
  return b.toString();
 }
 /** Extract a "Key Points" heading+list from the tree (site parity:
  *  the box is shown separately, never duplicated inside the body).
  *  Returns the points, or empty list. Mutates the tree. */
 public static List<String> extractKeyPoints(Node root){
  List<String> out=new ArrayList<>();
  extractKp(root,out);
  return out;
 }
 static boolean extractKp(Node parent,List<String> out){
  for(int i=0;i<parent.children.size();i++){
   Node n=parent.children.get(i);
   if(n.isText())continue;
   if((n.tag.matches("h[2-4]")||n.tag.equals("p"))
      &&n.plainText().trim().matches("(?i)key\\s*points\\s*:?")){
    for(int j=i+1;j<parent.children.size();j++){
     Node sib=parent.children.get(j);
     if(sib.isText()&&sib.text.trim().isEmpty())continue;
     if(sib.tag.equals("ul")||sib.tag.equals("ol")){
      for(Node li:sib.children)
       if(li.tag.equals("li")&&!li.plainText().isEmpty())out.add(li.plainText());
      parent.children.remove(j);parent.children.remove(i);
      return true;
     }
     break;
    }
   }
   if(extractKp(n,out))return true;
  }
  return false;
 }
}
