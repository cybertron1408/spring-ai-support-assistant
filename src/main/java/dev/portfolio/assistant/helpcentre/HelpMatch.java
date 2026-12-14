package dev.portfolio.assistant.helpcentre;

/** A help-centre section found for a question, with its cosine similarity to the question. */
public record HelpMatch(String id, String slug, String article, String section, String body, double score) {
}
