package io.quarkus.docs.generation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class AssembleDownstreamDocumentationTest {

    private static final String EPOLL = "tooltip:epoll[EPOLL (Linux Only) "
            + "link\\:https\\://man7.org/linux/man-pages/man7/epoll.7.html[See epoll man page\\].]";

    @Test
    public void tooltipTextEndsAtTheFirstUnescapedBracket() {
        assertEquals("a|*epoll*: EPOLL (Linux Only) link:https://man7.org/linux/man-pages/man7/epoll.7.html"
                + "[See epoll man page].\n\n*all*: All identifiers: quoted.",
                AssembleDownstreamDocumentation.rewriteTooltips(
                        "a|" + EPOLL + ", tooltip:all[All identifiers\\: quoted.]"));
    }

    @Test
    public void defaultValueTooltipKeepsOnlyTheValue() {
        assertEquals("|*epoll*\n", AssembleDownstreamDocumentation.rewriteTooltips("|" + EPOLL + "\n"));
    }
}
