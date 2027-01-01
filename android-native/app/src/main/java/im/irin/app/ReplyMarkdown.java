package im.irin.app;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.*;
import android.widget.*;
import org.commonmark.node.*;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.task.list.items.TaskListItemMarker;

// Native selectable text. Never execute HTML or fetch model-supplied images.
final class ReplyMarkdown {
 private final MainActivity a;
 ReplyMarkdown(MainActivity host){a=host;}

 void show(LinearLayout parent,String source){
  for(Node n=Markdown.parse(source).getFirstChild();n!=null;n=n.getNext())block(parent,n,0);
 }
 private TextView label(CharSequence text,int size,boolean bold){
  TextView t=a.text("",size,a.ink,bold);
  t.setTextIsSelectable(true);
  t.setLinkTextColor(a.accent);
  t.setLineSpacing(a.dp(2),1.06f);
  t.setText(text);
  t.setPadding(0,a.dp(ViewTokens.TIGHT),0,a.dp(ViewTokens.TIGHT));
  return t;
 }
 private void block(LinearLayout parent,Node n,int depth){
  if(depth>32)return;
  if(n instanceof ThematicBreak){
   android.view.View rule=new android.view.View(a);rule.setBackgroundColor(a.border);
   parent.addView(rule,-1,a.dp(1));return;
  }
  if(n instanceof FencedCodeBlock||n instanceof IndentedCodeBlock||n instanceof TableBlock){
   HorizontalScrollView hs=new HorizontalScrollView(a);
   hs.setFillViewport(true);hs.setBackground(a.bg(a.soft,ViewTokens.RADIUS,false));parent.addView(hs,-1,-2);
   if(n instanceof TableBlock){
    TableLayout grid=new TableLayout(a);hs.addView(grid);
    for(Node section=n.getFirstChild();section!=null;section=section.getNext()){
     for(Node row=section.getFirstChild();row!=null;row=row.getNext()){
      TableRow tr=new TableRow(a);grid.addView(tr);
      if(section instanceof TableHead)tr.setBackgroundColor(a.border);
      for(Node cell=row.getFirstChild();cell!=null;cell=cell.getNext()){
       TextView t=label(content(cell),14,section instanceof TableHead);
       t.setMaxWidth(a.dp(240));t.setPadding(a.dp(10),a.dp(7),a.dp(10),a.dp(7));
       tr.addView(t);
      }
     }
    }
   }else{
    String code=n instanceof FencedCodeBlock f?f.getLiteral():((IndentedCodeBlock)n).getLiteral();
    TextView t=label(code.replaceFirst("\\n$",""),14,false);
    t.setTypeface(Typeface.MONOSPACE);t.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));hs.addView(t);
   }
   a.gap(parent,ViewTokens.CONTROL_GAP);return;
  }
  if(n instanceof BlockQuote){
   LinearLayout box=a.col();box.setBackground(a.bg(a.soft,ViewTokens.RADIUS,false));
   box.setPadding(a.dp(12),a.dp(4),a.dp(8),a.dp(4));parent.addView(box);
   for(Node c=n.getFirstChild();c!=null;c=c.getNext())block(box,c,depth+1);
   return;
  }
  if(n instanceof ListBlock){
   int number=n instanceof OrderedList o?o.getMarkerStartNumber():0;
   for(Node item=n.getFirstChild();item!=null;item=item.getNext()){
    LinearLayout r=a.row();r.setGravity(android.view.Gravity.TOP);parent.addView(r);
    Node first=item.getFirstChild();
    String bullet=n instanceof OrderedList?(number++)+". ":"•  ";
    if(first instanceof TaskListItemMarker task){bullet=task.isChecked()?"☑ ":"☐ ";first=first.getNext();}
    TextView marker=label(bullet,16,true);marker.setTextColor(a.accent);r.addView(marker);
    LinearLayout body=a.col();a.weight(r,body);
    for(Node c=first;c!=null;c=c.getNext())block(body,c,depth+1);
   }
   return;
  }
  int size=n instanceof Heading h?Math.max(17,24-2*h.getLevel()):16;
  parent.addView(label(content(n),size,n instanceof Heading));
 }
 private CharSequence content(Node n){
  SpannableStringBuilder out=new SpannableStringBuilder();inline(n,out,0);return out;
 }
 private void inline(Node n,SpannableStringBuilder out,int depth){
  if(depth>64)return;
  int start=out.length();
  if(n instanceof Text t)out.append(t.getLiteral());
  else if(n instanceof Code t)out.append(t.getLiteral());
  else if(n instanceof HtmlInline t)out.append(t.getLiteral());
  else if(n instanceof HtmlBlock t)out.append(t.getLiteral());
  else if(n instanceof SoftLineBreak||n instanceof HardLineBreak)out.append('\n');
  else for(Node c=n.getFirstChild();c!=null;c=c.getNext())inline(c,out,depth+1);
  if(out.length()==start)return;
  Object span=null;
  if(n instanceof StrongEmphasis)span=new StyleSpan(Typeface.BOLD);
  else if(n instanceof Emphasis)span=new StyleSpan(Typeface.ITALIC);
  else if(n instanceof Strikethrough)span=new StrikethroughSpan();
  else if(n instanceof Code){
   span=new TypefaceSpan("monospace");
   out.setSpan(new BackgroundColorSpan(a.soft),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  }else if(n instanceof Link link&&link.getDestination().matches("(?i)https?://[^\\s]+"))
   span=new URLSpan(link.getDestination());
  if(span!=null)out.setSpan(span,start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
 }
}
