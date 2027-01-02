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
 private final boolean note;
 ReplyMarkdown(MainActivity host){this(host,false);}
 ReplyMarkdown(MainActivity host,boolean note){a=host;this.note=note;}

 // Only user notes may request media from the workspace asset host.
 private boolean noteParagraph(LinearLayout parent,Node paragraph){
  boolean found=false;
  SpannableStringBuilder text=new SpannableStringBuilder();
  for(Node child=paragraph.getFirstChild();child!=null;child=child.getNext()){
   if(child instanceof org.commonmark.node.Image image){
    String url=image.getDestination();
    try{a.modules.URIcheck(url);}catch(Exception ignored){inline(child,text,0);continue;}
    found=true;
    if(!text.toString().isBlank())parent.addView(label(text,17,false));
    text=new SpannableStringBuilder();
    ImageView photo=new ImageView(a);
    photo.setContentDescription(content(child));
    photo.setBackground(a.bg(a.soft,ViewTokens.RADIUS,false));
    photo.setClipToOutline(true);
    photo.setAdjustViewBounds(true);
    photo.setMinimumHeight(a.dp(ViewTokens.TOUCH));
    photo.setOnClickListener(v->new PhotoViewer(a,java.util.Collections.singletonList(url),0));
    parent.addView(photo,-1,-2);
    a.modules.thumbnail(url,photo);
    a.gap(parent,ViewTokens.GAP);
   }else inline(child,text,0);
  }
  if(found&&!text.toString().isBlank())parent.addView(label(text,17,false));
  return found;
 }

 void show(LinearLayout parent,String source){
  for(Node n=Markdown.parse(source).getFirstChild();n!=null;n=n.getNext())block(parent,n,0);
 }
 private TextView label(CharSequence text,int size,boolean bold){
  TextView t=a.text("",size,a.ink,bold);
  t.setTextIsSelectable(true);
  t.setLinkTextColor(a.accent);
  t.setLineSpacing(a.dp(ViewTokens.GAP/2),1.10f);
  t.setText(text);
  t.setPadding(0,a.dp(ViewTokens.TIGHT),0,a.dp(ViewTokens.TIGHT));
  return t;
 }
 private void block(LinearLayout parent,Node n,int depth){
  if(depth>32)return;
  if(note&&n instanceof Paragraph&&noteParagraph(parent,n))return;
  if(n instanceof ThematicBreak){
   android.view.View rule=new android.view.View(a);rule.setBackgroundColor(a.border);
   parent.addView(rule,-1,a.dp(1));return;
  }
  if(n instanceof FencedCodeBlock||n instanceof IndentedCodeBlock||n instanceof TableBlock){
   HorizontalScrollView hs=new HorizontalScrollView(a);
   hs.setFillViewport(true);hs.setClipToOutline(true);hs.setBackground(a.bg(a.soft,ViewTokens.RADIUS,false));parent.addView(hs,-1,-2);
   if(n instanceof TableBlock){
    TableLayout grid=new TableLayout(a);hs.addView(grid);
    for(Node section=n.getFirstChild();section!=null;section=section.getNext()){
     for(Node row=section.getFirstChild();row!=null;row=row.getNext()){
      TableRow tr=new TableRow(a);grid.addView(tr);
      if(section instanceof TableHead)tr.setBackgroundColor(a.surface);
      for(Node cell=row.getFirstChild();cell!=null;cell=cell.getNext()){
       TextView t=label(content(cell),14,section instanceof TableHead);
       t.setMaxWidth(a.dp(240));t.setPadding(a.dp(ViewTokens.INSET),a.dp(ViewTokens.GAP),a.dp(ViewTokens.INSET),a.dp(ViewTokens.GAP));
       tr.addView(t);
      }
     }
    }
   }else{
    String code=n instanceof FencedCodeBlock f?f.getLiteral():((IndentedCodeBlock)n).getLiteral();
    TextView copy=label(Ui.t("复制"),13,true);
    copy.setTextIsSelectable(false);copy.setTextColor(a.accent);
    copy.setGravity(android.view.Gravity.END|android.view.Gravity.CENTER_VERTICAL);
    copy.setMinHeight(a.dp(ViewTokens.TOUCH));
    copy.setOnClickListener(v->a.getSystemService(android.content.ClipboardManager.class)
        .setPrimaryClip(android.content.ClipData.newPlainText("Code",code)));
    parent.addView(copy,parent.indexOfChild(hs));
    TextView t=label(code.replaceFirst("\\n$",""),14,false);
    t.setTypeface(Typeface.MONOSPACE);int inset=a.dp(ViewTokens.INSET);t.setPadding(inset,inset,inset,inset);t.setHorizontallyScrolling(true);hs.addView(t);
   }
   a.gap(parent,ViewTokens.CONTROL_GAP);return;
  }
  if(n instanceof BlockQuote){
   LinearLayout box=a.col();box.setBackground(a.bg(a.soft,ViewTokens.RADIUS,false));
   int pad=a.dp(ViewTokens.INSET);box.setPadding(pad,0,pad,0);parent.addView(box);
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
    TextView marker=label(bullet,16,true);marker.setTextColor(a.accent);marker.setPadding(0,a.dp(ViewTokens.GAP/2),a.dp(ViewTokens.GAP/2),0);r.addView(marker);
    LinearLayout body=a.col();a.weight(r,body);
    for(Node c=first;c!=null;c=c.getNext())block(body,c,depth+1);
   }
   return;
  }
  boolean heading=n instanceof Heading;
  int level=heading?((Heading)n).getLevel():0;
  TextView line=label(content(n),level==1?28:level==2?21:17,heading);
  int small=a.dp(ViewTokens.GAP/2);
  if(heading){
   line.setAccessibilityHeading(true);
   line.setPadding(0,a.dp(ViewTokens.INSET),0,small);
  }else if(n.getParent() instanceof ListItem)line.setPadding(0,small,0,small);
  parent.addView(line);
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
   out.setSpan(new ForegroundColorSpan(a.accent),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  }else if(n instanceof Link link&&link.getDestination().matches("(?i)https?://[^\\s]+"))
   span=new URLSpan(link.getDestination());
  if(span!=null)out.setSpan(span,start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
 }
}
