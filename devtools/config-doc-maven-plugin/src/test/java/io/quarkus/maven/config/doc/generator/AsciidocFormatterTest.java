package io.quarkus.maven.config.doc.generator;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AsciidocFormatterTest {

    private final AsciidocFormatter formatter = new AsciidocFormatter(null, null, true);

    @Test
    void tooltipKeepsTheOpeningBracketOfALink() {
        // only ']' is escaped, so that the macro does not end early: an escaped '[' would keep its backslash in the tooltip
        assertThat(formatter.tooltip("epoll",
                "EPOLL (Linux Only)\n+\nlink:https://man7.org/linux/man-pages/man7/epoll.7.html[See epoll man page]."))
                .isEqualTo("tooltip:epoll[EPOLL (Linux Only) "
                        + "link\\:https\\://man7.org/linux/man-pages/man7/epoll.7.html[See epoll man page\\].]");
    }
}
