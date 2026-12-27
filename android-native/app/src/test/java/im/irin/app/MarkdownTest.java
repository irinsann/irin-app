package im.irin.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class MarkdownTest {
 @Test public void blocksAndImages(){
  String html=Markdown.render("# 日迹\n\n> 引用\n\n1. **重点**\n\n![原图](https://assets.irin.im/a.png)\n\n```java\nint n=2;\n```");
  for(String tag:new String[]{"<h1>","<blockquote>","<ol>","<strong>","<img ","<pre>","language-java"})assertTrue(html,html.contains(tag));
 }
 @Test public void extensions(){
  String html=Markdown.render("| 日期 | 内容 |\n| --- | --- |\n| 今天 | ~~删除~~ |\n\n- [x] 任务\n\nhttps://example.org\n\n正文[^1]\n\n[^1]: 注释");
  for(String tag:new String[]{"<table>","<del>","checkbox","href=\"https://example.org","注释"})assertTrue(html,html.contains(tag));
 }
 @Test public void untrusted(){String html=Markdown.render("<script>alert(1)</script>\n\n[危险](javascript:alert)");assertFalse(html.contains("<script>"));assertFalse(html.contains("href=\"javascript:"));}
}
