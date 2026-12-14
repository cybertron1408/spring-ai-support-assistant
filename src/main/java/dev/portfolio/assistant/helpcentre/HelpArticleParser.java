package dev.portfolio.assistant.helpcentre;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a markdown article into its "## " sections. The article title is the "# " heading; text before the
 * first section becomes an "Overview" section. Lists and paragraphs are kept as written, since the model reads
 * the sections as they are.
 */
public final class HelpArticleParser {

    private HelpArticleParser() {
    }

    public static List<HelpSection> parse(String slug, String markdown) {
        String article = null;
        String section = "Overview";
        StringBuilder body = new StringBuilder();
        List<HelpSection> sections = new ArrayList<>();
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            if (line.startsWith("# ") && article == null) {
                article = line.substring(2).strip();
            }
            else if (line.startsWith("## ")) {
                add(sections, slug, article, section, body);
                section = line.substring(3).strip();
                body.setLength(0);
            }
            else {
                body.append(line).append('\n');
            }
        }
        add(sections, slug, article, section, body);
        if (article == null) {
            throw new IllegalArgumentException("Help article " + slug + " has no '# ' title");
        }
        return sections;
    }

    private static void add(List<HelpSection> sections, String slug, String article, String section,
            StringBuilder body) {
        String text = body.toString().strip();
        if (!text.isEmpty()) {
            if (article == null) {
                throw new IllegalArgumentException("Help article " + slug + " has text before its '# ' title");
            }
            sections.add(new HelpSection(slug, article, section, text));
        }
    }
}
