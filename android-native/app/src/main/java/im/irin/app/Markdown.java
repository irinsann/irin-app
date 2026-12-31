package im.irin.app;

import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.footnotes.FootnotesExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import java.util.*;

final class Markdown {
 private static final List<Extension> FEATURES=Arrays.asList(
  TablesExtension.create(),StrikethroughExtension.create(),TaskListItemsExtension.create(),
  AutolinkExtension.create(),FootnotesExtension.create());
 private static final Parser PARSER=Parser.builder().extensions(FEATURES).build();
 private static final HtmlRenderer HTML=HtmlRenderer.builder().extensions(FEATURES).escapeHtml(true).sanitizeUrls(true).build();
 static org.commonmark.node.Node parse(String source){return PARSER.parse(source);}
 static String render(String source){return HTML.render(parse(source));}
}
