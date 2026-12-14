package dev.portfolio.assistant.helpcentre;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class HelpArticleParserTest {

    @Test
    void splitsAnArticleIntoSectionsKeepingParagraphsAndLists() {
        List<HelpSection> sections = HelpArticleParser.parse("refunds", """
                # Refunds

                Read this first.

                ## Who can get one
                Any captured payment.

                - within 30 days
                - one open request

                ## How long it takes
                UPI: 1 to 3 days.
                """);

        assertThat(sections).extracting(HelpSection::section)
            .containsExactly("Overview", "Who can get one", "How long it takes");
        assertThat(sections.get(1).body()).isEqualTo("Any captured payment.\n\n- within 30 days\n- one open request");
        assertThat(sections.get(1).id()).isEqualTo("refunds#who-can-get-one");
        assertThat(sections.get(2).embeddingText()).startsWith("Article: Refunds\nSection: How long it takes\n\n");
    }

    @Test
    void needsATitle() {
        assertThatThrownBy(() -> HelpArticleParser.parse("x", "## Only a section\ntext"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
