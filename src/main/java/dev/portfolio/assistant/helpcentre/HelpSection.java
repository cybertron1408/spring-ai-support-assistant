package dev.portfolio.assistant.helpcentre;

/** One "## " section of a help-centre article: the unit that gets embedded and retrieved. */
public record HelpSection(String slug, String article, String section, String body) {

    public String id() {
        return slug + "#" + section.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }

    /** The text that is embedded: titles included, so a question about "refund timelines" finds the right part. */
    public String embeddingText() {
        return "Article: " + article + "\nSection: " + section + "\n\n" + body;
    }
}
