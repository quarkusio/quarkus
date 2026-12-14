package io.quarkus.qute;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.Reader;
import java.io.StringReader;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

import org.junit.jupiter.api.Test;

import io.quarkus.qute.Expression.Part;
import io.quarkus.qute.TemplateException.Builder;
import io.quarkus.qute.TemplateLocator.TemplateLocation;
import io.quarkus.qute.TemplateNode.Origin;

public class ParserTest {

    @Test
    public void testSectionEndValidation() {
        assertParserError("{#if test}Hello {name}!{/for}", ParserError.SECTION_END_DOES_NOT_MATCH_START,
                "Parser error: section end tag [for] does not match the start tag [if]", 1);
        assertParserError("{#for i in items}{#if test}Hello {name}!{/for}", ParserError.SECTION_END_DOES_NOT_MATCH_START,
                "Parser error: section end tag [for] does not match the start tag [if]", 1);
    }

    @Test
    public void testSectionBlockEndValidation() {
        assertParserError("{#if test}Hello{#else}Hi{/elsa}{/if}", ParserError.SECTION_BLOCK_END_DOES_NOT_MATCH_START,
                "Parser error: section block end tag [elsa] does not match the start tag [else]", 1);
    }

    @Test
    public void testUnterminatedTag() {
        assertParserError("{#if test}Hello {name}", ParserError.UNTERMINATED_SECTION,
                "Parser error: unterminated section [if] detected", 1);
        assertParserError("{#if test}Hello {#for i in items}", ParserError.UNTERMINATED_SECTION,
                "Parser error: unterminated section [for] detected", 1);
    }

    @Test
    public void testSectionEndWithoutStart() {
        assertParserError("Hello {/}", ParserError.SECTION_START_NOT_FOUND,
                "Parser error: section start tag found for {/}", 1);
        assertParserError("{#if true}Bye...{/if} Hello {/if}", ParserError.SECTION_START_NOT_FOUND,
                "Parser error: section start tag found for {/if}", 1);
    }

    @Test
    public void testNonexistentHelper() {
        assertParserError("Hello!\n {#foo test/}", ParserError.NO_SECTION_HELPER_FOUND,
                "Parser error: no section helper found for {#foo test/}", 2);
    }

    @Test
    public void testNoSectionName() {
        assertParserError("Hello! {# foo=1 /}", ParserError.NO_SECTION_NAME,
                "Parser error: no section name declared for {# foo=1 /}", 1);
        assertParserError("Hello! {# for i in items}{/for}", ParserError.NO_SECTION_NAME,
                "Parser error: no section name declared for {# for i in items}", 1);
    }

    @Test
    public void testIgnoreInvalidIdentifier() {
        Engine engine = Engine.builder().addDefaults().build();
        assertEquals("{\"foo\":\"bar\"} bar {'} baz ZX80",
                engine.parse("{\"foo\":\"bar\"} {_foo} {'} {1foo} {čip}").data("_foo", "bar").data("1foo", "baz")
                        .data("čip", "ZX80").render());
    }

    @Test
    public void testEscapingDelimiters() {
        Engine engine = Engine.builder().addDefaults().build();
        assertEquals("{foo} bar \\ignored {čip}",
                engine.parse("\\{foo\\} {foo} \\ignored \\{čip}").data("foo", "bar").render());
    }

    @Test
    public void testTypeInfos() {
        Engine engine = Engine.builder().addDefaultSectionHelpers()
                .build();
        Template template = engine.parse("{@org.acme.Foo foo}"
                + "{@java.util.List<org.acme.Label> labels}"
                + "{@org.acme.Machine machine}"
                + "{foo.name}"
                + "{#for item in foo.items}"
                + "{item.name}{bar.name}"
                + "{/for}"
                + "{#each labels}"
                + "{it.name}"
                + "{it_hasNext}"
                + "{/each}"
                + "{inject:bean.name}"
                + "{#each inject:bean.labels('foo')}"
                + "{it.value}"
                + "{/each}"
                + "{#set baz=foo.bar}"
                + "{baz.name}"
                + "{baz.getName(baz.age)}"
                + "{/set}"
                + "{#for foo in foos}"
                + "{foo.baz}"
                + "{/for}"
                + "{foo.call(labels,bar)}"
                + "{#when machine.status}{#is OK}..{#is NOK}{/when}"
                + "{not_typesafe}");
        List<Expression> expressions = template.getExpressions();

        assertExpr(expressions, "foo.name", 2, "|org.acme.Foo|.name");

        Expression fooItems = find(expressions, "foo.items");
        assertExpr(expressions, "foo.items", 2, "|org.acme.Foo|.items<loop-element>");
        assertExpr(expressions, "item.name", 2, "item<loop#" + fooItems.getGeneratedId() + ">.name");
        assertExpr(expressions, "bar.name", 2, null);

        Expression labels = find(expressions, "labels");
        assertExpr(expressions, "labels", 1, "|java.util.List<org.acme.Label>|<loop-element>");
        assertExpr(expressions, "it.name", 2, "it<loop#" + labels.getGeneratedId() + ">.name");

        assertExpr(expressions, "inject:bean.name", 2, "inject:bean.name");

        Expression beanLabels = find(expressions, "inject:bean.labels('foo')");
        assertExpr(expressions, "inject:bean.labels('foo')", 2, "inject:bean.labels('foo')<loop-element>");
        assertExpr(expressions, "it.value", 2, "it<loop#" + beanLabels.getGeneratedId() + ">.value");

        Expression fooBar = find(expressions, "foo.bar");
        assertExpr(expressions, "foo.bar", 2, "|org.acme.Foo|.bar");
        assertExpr(expressions, "baz.name", 2, "baz<set#" + fooBar.getGeneratedId() + ">.name");
        assertExpr(expressions, "foo.baz", 2, null);
        assertExpr(expressions, "foo.call(labels,bar)", 2, "|org.acme.Foo|.call(labels,bar)");

        Expression machineStatusExpr = find(expressions, "machine.status");
        assertExpr(expressions, "OK", 1, "OK<when#" + machineStatusExpr.getGeneratedId() + ">");

        assertExpr(expressions, "it_hasNext", 1, "|java.lang.Boolean|<metadata>");
        assertExpr(expressions, "not_typesafe", 1, null);
    }

    @Test
    public void testLines() {
        Engine engine = Engine.builder().addDefaultSectionHelpers()
                .build();
        Template template = engine.parse("{@org.acme.Foo foo}\n"
                + "<style type=\"text/css\">\n" +
                "body {\n" +
                "  font-family: sans-serif;\n" +
                "}\n"
                + "{#for item in foo.items}\n\n"
                + "{item.name}"
                + "{/}");
        Origin fooItemsOrigin = find(template.getExpressions(), "foo.items").getOrigin();
        assertEquals(6, fooItemsOrigin.getLine());
        assertEquals(1, fooItemsOrigin.getLineCharacterStart());
        assertEquals(24, fooItemsOrigin.getLineCharacterEnd());
        Origin itemNameOrigin = find(template.getExpressions(), "item.name").getOrigin();
        assertEquals(8, itemNameOrigin.getLine());
        assertEquals(1, itemNameOrigin.getLineCharacterStart());
        assertEquals(11, itemNameOrigin.getLineCharacterEnd());
        ParameterDeclaration pd = template.getParameterDeclarations().get(0);
        assertEquals(1, pd.getOrigin().getLine());
        assertEquals("foo", pd.getKey());
        assertNull(pd.getDefaultValue());
    }

    @Test
    public void testNodeOrigin() {
        Engine engine = Engine.builder().addDefaultSectionHelpers()
                .build();
        Template template = engine.parse("12{foo}");
        Origin origin = find(template.getExpressions(), "foo").getOrigin();
        assertEquals(1, origin.getLine());
    }

    @Test
    public void testLinesAfterMultilineTags() {
        Engine engine = Engine.builder().addDefaults().build();
        // {foo} is always on line 5
        assertFooLine(engine, "a\n{#if true}b{/if}\n\n\n{foo}");
        // section tag
        assertFooLine(engine, "a\n{#if\n  true\n}b{/if}\n{foo}");
        // string literal in a section tag
        assertFooLine(engine, "a\n{#if 'b\n\n' }b{/if}\n{foo}");
        // comment
        assertFooLine(engine, "a\n{! one\n  two\n!}\n{foo}");
        // expression
        assertFooLine(engine, "a\n{bar\n  .or('x')\n}\n{foo}");
        // unparsed character data
        assertFooLine(engine, "a\n{| one\n  two\n|}\n{foo}");
        // escaped line separator
        assertFooLine(engine, "a\\\n\n\n\n{foo}");
    }

    @Test
    public void testMultilineTagOrigin() {
        Engine engine = Engine.builder().addDefaults().build();
        Template template = engine.parse("a\n  {bar\n  .or('x')}\n {foo}");
        Origin barOrigin = find(template.getExpressions(), "bar.or('x')").getOrigin();
        // The origin starts at the start delimiter
        assertEquals(2, barOrigin.getLine());
        assertEquals(3, barOrigin.getLineCharacterStart());
        // ... and ends at the end delimiter on the next line
        assertEquals(11, barOrigin.getLineCharacterEnd());
        Origin fooOrigin = find(template.getExpressions(), "foo").getOrigin();
        assertEquals(4, fooOrigin.getLine());
        assertEquals(2, fooOrigin.getLineCharacterStart());
        assertEquals(6, fooOrigin.getLineCharacterEnd());

        template = engine.parse("a\n{#if\n  bar\n}b{/if}");
        SectionNode ifNode = (SectionNode) template.findNodes(n -> n instanceof SectionNode).iterator().next();
        assertEquals(2, ifNode.getOrigin().getLine());
        assertEquals(1, ifNode.getOrigin().getLineCharacterStart());
        // Section parameter expressions share the origin of the section tag
        Origin conditionOrigin = find(template.getExpressions(), "bar").getOrigin();
        assertEquals(2, conditionOrigin.getLine());

        // The standalone lines removal and rendering is not affected
        assertEquals("b\n", engine.parse("{#if\n  true\n}\nb\n{/if}").render());
        assertEquals("a\\\nb", engine.parse("a\\\nb").render());
    }

    @Test
    public void testLinesCrLf() {
        Engine engine = Engine.builder().addDefaults().build();
        assertFooLine(engine, "a\r\n{#if\r\n  true\r\n}b{/if}\r\n{foo}");
        assertFooLine(engine, "a\r\n{! one\r\n  two\r\n!}\r\n{foo}");
        assertFooLine(engine, "a\r\n{bar\r\n  .or('x')\r\n}\r\n{foo}");
        assertFooLine(engine, "a\r\n{| one\r\n  two\r\n|}\r\n{foo}");
        assertFooLine(engine, "a\\\r\n\r\n\r\n\r\n{foo}");

        // LF and CRLF line separators must result in the same line character
        Origin lfOrigin = find(engine.parse("a\n  {foo}").getExpressions(), "foo").getOrigin();
        Origin crLfOrigin = find(engine.parse("a\r\n  {foo}").getExpressions(), "foo").getOrigin();
        assertEquals(2, lfOrigin.getLine());
        assertEquals(3, lfOrigin.getLineCharacterStart());
        assertEquals(7, lfOrigin.getLineCharacterEnd());
        assertEquals(2, crLfOrigin.getLine());
        assertEquals(3, crLfOrigin.getLineCharacterStart());
        assertEquals(7, crLfOrigin.getLineCharacterEnd());

        crLfOrigin = find(engine.parse("{bar\r\n  .baz}\r\n {foo}").getExpressions(), "foo").getOrigin();
        assertEquals(3, crLfOrigin.getLine());
        assertEquals(2, crLfOrigin.getLineCharacterStart());
    }

    @Test
    public void testParserErrorLineAfterMultilineTag() {
        assertParserError("a\n{#if\n  true\n}b{/if}\n{#unknown /}", ParserError.NO_SECTION_HELPER_FOUND,
                "Parser error: no section helper found for {#unknown /}", 5);
        // The error refers to the start of the tag
        assertParserError("a\n{#unknown\n  foo\n/}", ParserError.NO_SECTION_HELPER_FOUND,
                "Parser error: no section helper found for {#unknown\n  foo\n/}", 2);
        assertParserError("a\n{! comment\n!}\n{foo\n.bar", ParserError.UNTERMINATED_EXPRESSION,
                "Parser error: unexpected non-text buffer at the end of the template - unterminated expression: foo\n.bar", 4);
    }

    private void assertFooLine(Engine engine, String content) {
        Template template = engine.parse(content);
        assertEquals(5, find(template.getExpressions(), "foo").getOrigin().getLine(), content);
    }

    @Test
    public void testWithTemplateLocator() {
        Engine engine = Engine.builder().addDefaultSectionHelpers().addLocator(id -> Optional.of(new TemplateLocation() {

            @Override
            public Reader read() {
                return new StringReader("{#if}");
            }

            @Override
            public Optional<Variant> getVariant() {
                return Optional.empty();
            }

        })).build();
        assertThatExceptionOfType(TemplateException.class)
                .isThrownBy(() -> engine.getTemplate("foo.html"))
                .withMessage(
                        "Parser error in template [foo.html:1]: mandatory section parameters not declared for {#if}: [condition]")
                .hasFieldOrProperty("origin");
    }

    @Test
    public void testSourceUriInTemplateException() {
        URI sourceUri = URI.create("file:///path/to/foo.html");
        Engine engine = Engine.builder().addDefaultSectionHelpers().addLocator(id -> Optional.of(new TemplateLocation() {

            @Override
            public Reader read() {
                return new StringReader("{#if}");
            }

            @Override
            public Optional<Variant> getVariant() {
                return Optional.empty();
            }

            @Override
            public Optional<URI> getSource() {
                return Optional.of(sourceUri);
            }
        })).build();
        try {
            engine.getTemplate("foo.html");
            fail("No parser error found");
        } catch (TemplateException expected) {
            assertEquals(
                    "Parser error in template [file:///path/to/foo.html:1]: mandatory section parameters not declared for {#if}: [condition]",
                    expected.getMessage());
            assertNotNull(expected.getOrigin());
            assertEquals(sourceUri, expected.getOrigin().getSourceUri().orElse(null));
        }
    }

    @Test
    public void testSectionParameters() {
        assertParams("item.active || item.sold", "item.active", "||", "item.sold");
        assertParams("!(item.active || item.sold) || true", "!(item.active || item.sold)", "||", "true");
        assertParams("(item.active && (item.sold || false)) || user.loggedIn", "(item.active && (item.sold || false))", "||",
                "user.loggedIn");
        assertParams("this.get('name') is null", "this.get('name')", "is", "null");
        assertParserError("{#if 'foo is null}{/}", ParserError.UNTERMINATED_STRING_LITERAL,
                "Parser error: unexpected non-text buffer at the end of the template - unterminated string literal: #if 'foo is null}{/}",
                1);
        assertParserError("{#if (foo || bar}{/}", ParserError.UNTERMINATED_STRING_LITERAL_OR_COMPOSITE_PARAMETER,
                "Parser error: unterminated string literal or composite parameter detected for [#if (foo || bar]", 1);
        assertParams("item.name == 'foo' and item.name is false", "item.name", "==", "'foo'", "and", "item.name", "is",
                "false");
        assertParams("(item.name == 'foo') and (item.name is false)", "(item.name == 'foo')", "and", "(item.name is false)");
        assertParams("(item.name != 'foo') || (item.name == false)", "(item.name != 'foo')", "||", "(item.name == false)");
        assertParams("foo.codePointCount(0, foo.length) baz=bar", "foo.codePointCount(0, foo.length)", "baz=bar");
        assertParams("foo.codePointCount( 0 , foo.length( 1)) baz=bar", "foo.codePointCount( 0 , foo.length( 1))", "baz=bar");
        assertParams("item.name = 'foo' item.surname  = 'bar'", "item.name='foo'", "item.surname='bar'");
    }

    @Test
    public void testWhitespace() {
        Engine engine = Engine.builder().addDefaults().build();
        assertEquals("Hello world", engine.parse("{#if true  }Hello {name }{/if  }").data("name", "world").render());
        assertEquals("Hello world", engine.parse("{#if true \n }Hello {name }{/if  }").data("name", "world").render());
        assertEquals("Hello world", engine.parse("{#if true \n || false}Hello {name }{/if  }").data("name", "world").render());
        assertEquals("Hello world", engine.parse("Hello {name ?: 'world'  }").render());
    }

    @Test
    public void testCdata() {
        Engine engine = Engine.builder().addDefaults().build();
        String jsSnippet = "<script>const foo = function(){alert('bar');};</script>";
        assertThatExceptionOfType(Exception.class)
                .isThrownBy(() -> engine.parse("Hello {name} " + jsSnippet));

        assertEquals("Hello world <script>const foo = function(){alert('bar');};</script>", engine.parse("Hello {name} {|"
                + jsSnippet
                + "|}").data("name", "world").render());
        assertEquals("Hello world <strong>", engine.parse("Hello {name} {|<strong>|}").data("name", "world").render());
        assertEquals("Hello {name} world", engine.parse("Hello{| {name} |}{name}").data("name", "world").render());

        // Multi-pipe CDATA: 4 pipes
        assertEquals("hello", engine.parse("{||||hello||||}").render());
        // Multi-pipe CDATA: 3 pipes
        assertEquals("text", engine.parse("{|||text|||}").render());
        // Multi-pipe CDATA: content with |} inside is safe
        assertEquals("hello |}world", engine.parse("{||||hello |}world||||}").render());
        // Multi-pipe CDATA: content with ||} inside is safe
        assertEquals("x |||}y", engine.parse("{||||x |||}y||||}").render());
        // Multi-pipe CDATA alongside regular expressions
        assertEquals("Hello world safe|}end",
                engine.parse("Hello {name} {||||safe|}end||||}").data("name", "world").render());
        // Multi-pipe CDATA: content with Qute expressions is not parsed
        assertEquals("{name}", engine.parse("{|||{name}|||}").render());

        // Empty unparsed character data - regression #57646
        assertEquals("", engine.parse("{||}").render());
        // All-pipe unparsed character data is treated as content (backward compatibility)
        assertEquals("|", engine.parse("{|||}").render());
        assertEquals("||", engine.parse("{||||}").render());
    }

    @Test
    public void testRawContent() {
        SectionHelperFactory<?> rawFactory = new SectionHelperFactory<SectionHelper>() {
            @Override
            public SectionHelper initialize(SectionInitContext context) {
                return new SectionHelper() {
                    @Override
                    public CompletionStage<ResultNode> resolve(SectionResolutionContext context) {
                        return context.execute();
                    }
                };
            }

            @Override
            public boolean rawContent() {
                return true;
            }
        };
        Engine engine = Engine.builder().addDefaults().addSectionHelper("raw", rawFactory).build();
        // Expressions inside {#raw} are not parsed
        assertEquals("{name}", engine.parse("{#raw}{name}{/raw}").render());
        // Section tags inside {#raw} are not parsed
        assertEquals("{#if true}hello{/if}", engine.parse("{#raw}{#if true}hello{/if}{/raw}").render());
        // Content before and after the section is parsed normally
        assertEquals("world {name} world",
                engine.parse("{name} {#raw}{name}{/raw} {name}").data("name", "world").render());
        // JS-like content with braces
        assertEquals("function(){alert('bar');}",
                engine.parse("{#raw}function(){alert('bar');}{/raw}").render());
        // Nested raw section tags are handled correctly
        assertEquals("{#raw}inner{/raw}",
                engine.parse("{#raw}{#raw}inner{/raw}{/raw}").render());
        // Multiline content preserves line breaks
        assertEquals("line1\nline2\nline3",
                engine.parse("{#raw}line1\nline2\nline3{/raw}").render());
        // CDATA delimiters are not parsed inside raw content
        assertEquals("{|foo|}",
                engine.parse("{#raw}{|foo|}{/raw}").render());
        // Combined: multiline, nested raw, cdata, section tag, incomplete expression
        assertEquals("""
                {#raw}
                {|cdata|}
                {#if true}yes{/if}
                {foo
                {/raw}""",
                engine.parse("""
                        {#raw}{#raw}
                        {|cdata|}
                        {#if true}yes{/if}
                        {foo
                        {/raw}{/raw}""").render());
        // Whitespace in end tag is tolerated
        assertEquals("hello",
                engine.parse("{#raw}hello{/raw }").render());
        // Nested raw section with parameters
        assertEquals("{#raw param}inner{/raw}",
                engine.parse("{#raw}{#raw param}inner{/raw}{/raw}").render());
        // CRLF line endings are counted as single line breaks
        assertEquals("a\r\nb",
                engine.parse("{#raw}a\r\nb{/raw}").render());
        // Unterminated raw section
        try {
            engine.parse("{#raw}hello");
            fail("No parser error found");
        } catch (TemplateException expected) {
            assertEquals(ParserError.UNTERMINATED_SECTION, expected.getCode());
        }
    }

    @Test
    public void testRawContentTransform() {
        SectionHelperFactory<?> transformFactory = new SectionHelperFactory<SectionHelper>() {

            @Override
            public ParametersInfo getParameters() {
                return ParametersInfo.builder().addParameter("action").build();
            }

            @Override
            public SectionHelper initialize(SectionInitContext context) {
                String action = context.getParameter("action");
                return new SectionHelper() {

                    @Override
                    public CompletionStage<ResultNode> resolve(SectionResolutionContext context) {
                        return context.execute().thenApply(resultNode -> {
                            String text = ((TextNode) resultNode).getValue();
                            if ("upper".equals(action)) {
                                text = text.toUpperCase();
                            }
                            return new SingleResultNode(text);
                        });
                    }
                };
            }

            @Override
            public boolean rawContent() {
                return true;
            }
        };
        Engine engine = Engine.builder().addDefaults().addSectionHelper("transform", transformFactory).build();
        assertEquals("HELLO {NAME}!", engine.parse("{#transform action=upper}Hello {name}!{/transform}").render());
    }

    @Test
    public void testRemoveStandaloneLines() {
        Engine engine = Engine.builder().addDefaults().removeStandaloneLines(true).build();
        String content = "{@java.lang.String foo}\n" // -> standalone
                + "\n"
                + " {! My comment !} \n"
                + "  {#for i in 5}\n" // -> standalone
                + "{i_index}:\n"
                + "{/} "; // -> standalone
        assertEquals("\n0:\n1:\n2:\n3:\n4:\n", engine.parse(content).render());
        assertEquals("bar\n", engine.parse("{foo}\n").data("foo", "bar").render());
    }

    @Test
    public void testValidIdentifiers() {
        assertTrue(Identifiers.isValid("foo"));
        assertTrue(Identifiers.isValid("_foo"));
        assertTrue(Identifiers.isValid("foo$$bar"));
        assertTrue(Identifiers.isValid("1Foo_$"));
        assertTrue(Identifiers.isValid("1"));
        assertTrue(Identifiers.isValid("1?"));
        assertTrue(Identifiers.isValid("1:"));
        assertTrue(Identifiers.isValid("-foo"));
        assertTrue(Identifiers.isValid("foo["));
        assertTrue(Identifiers.isValid("foo^"));
        Engine engine = Engine.builder().addDefaults().build();
        assertThatExceptionOfType(TemplateException.class)
                .isThrownBy(() -> engine.parse("{foo\nfoo}"))
                .withMessage("Parser error: invalid identifier found [foo\nfoo]");
    }

    @Test
    public void testTextNodeCollapse() {
        Template template = Engine.builder().addDefaults().build().parse("Hello\nworld!{foo}next");
        List<TemplateNode> rootNodes = template.getNodes();
        assertEquals(3, rootNodes.size());
        assertEquals("Hello\nworld!", rootNodes.get(0).asText().getValue());
        assertTrue(rootNodes.get(1).isExpression());
        assertEquals("next", rootNodes.get(2).asText().getValue());
    }

    @Test
    public void testGetExpressions() {
        Template template = Engine.builder().addDefaults().build()
                .parse("{foo}{#each items}{it.name}{#for foo in foos}{foo.name}{/for}{/each}");
        List<Expression> expressions = template.getExpressions();
        assertEquals("foo", expressions.get(0).toOriginalString());
        assertEquals("items", expressions.get(1).toOriginalString());
        assertEquals("it.name", expressions.get(2).toOriginalString());
        assertEquals("foos", expressions.get(3).toOriginalString());
        assertEquals("foo.name", expressions.get(4).toOriginalString());
    }

    @Test
    public void testFindExpression() {
        Template template = Engine.builder().addDefaults().build()
                .parse("{foo}{#each items}{it.name}{#for foo in foos}\n{foo.name}{/for}{/each}");
        Expression fooExpr = template.findExpression(e -> e.toOriginalString().equals("foo"));
        assertNotNull(fooExpr);
        assertEquals(1, fooExpr.getOrigin().getLine());
        Expression itemsExpr = template.findExpression(e -> e.toOriginalString().equals("items"));
        assertNotNull(itemsExpr);
        Expression fooNameExpr = template.findExpression(e -> e.toOriginalString().equals("foo.name"));
        assertNotNull(fooNameExpr);
        assertEquals(2, fooNameExpr.getOrigin().getLine());
    }

    @Test
    public void testParserHook() {
        Template template = Engine.builder().addDefaults().addParserHook(new ParserHook() {
            @Override
            public void beforeParsing(ParserHelper parserHelper) {
                parserHelper.addContentFilter(contents -> contents.replace("bard", "bar"));
                parserHelper.addContentFilter(contents -> contents.replace("${", "$\\{"));
                parserHelper.addParameter("foo", String.class.getName());
            }
        }).build().parse("${foo}::{bard}");
        assertEquals("${foo}::true", template.data("bar", true).render());
        List<ParameterDeclaration> paramDeclarations = template.getParameterDeclarations();
        assertEquals(1, paramDeclarations.size());
        ParameterDeclaration pd = paramDeclarations.get(0);
        assertEquals("foo", pd.getKey());
        assertEquals("|java.lang.String|", pd.getTypeInfo());
        assertTrue(pd.getOrigin().isSynthetic());
    }

    @Test
    public void testStringLiteralWithTagEndDelimiter() {
        Engine engine = Engine.builder().addDefaults().addValueResolver(ValueResolver.builder().applyToBaseClass(String.class)
                .applyToName("lines").resolveSync(ctx -> ctx.getBase().toString().split("\\n")).build()).build();
        Map<String, String> map = new HashMap<>();
        map.put("path", "/foo/bar");
        Template template = engine.parse("{#for line in map.get('{foo}').lines.orEmpty}{line}{/for}");
        assertEquals("", template.data("map", map).render());
        template = engine.parse("{#for line in map.get(foo).lines}{line}{/for}");
        assertEquals("/foo/bar", template.data("map", map, "foo", "path").render());

        assertParserError("{#if map.get(\"{foo})}Bye...{/if}", ParserError.UNTERMINATED_STRING_LITERAL,
                "Parser error: unexpected non-text buffer at the end of the template - unterminated string literal: #if map.get(\"{foo})}Bye...{/if}",
                1);
    }

    @Test
    public void testNestedHintValidation() {
        Engine engine = Engine.builder().addDefaults().addValueResolver(new ReflectionValueResolver()).build();
        Template loopLetLet = engine.parse("{@org.acme.Foo foo}"
                + "{#for item in foo.items}"
                + "{#let names=item.names}"
                + "{#let size=names.size}"
                + "{size}"
                + "{/let}"
                + "{/let}"
                + "{/for}");
        List<Expression> expressions = loopLetLet.getExpressions();
        assertExpr(expressions, "foo.items", 2, "|org.acme.Foo|.items<loop-element>");
        Expression itemNames = find(expressions, "item.names");
        assertExpr(expressions, "names.size", 2, "names<set#" + itemNames.getGeneratedId() + ">.size");
        Expression namesSize = find(expressions, "names.size");
        assertExpr(expressions, "size", 1, "size<set#" + namesSize.getGeneratedId() + ">");
        assertEquals("2", loopLetLet.data("foo", new Foo()).render());

        Template loopLetLoopLet = engine.parse("{@org.acme.Foo foo}"
                + "{#for item in foo.items}"
                + "{#let names=item.names}"
                + "{#for name in names}"
                + "{#let upperCase=name.toUpperCase}"
                + ":{upperCase.length}"
                + "{/let}"
                + "{/for}"
                + "{/let}"
                + "{/for}");
        expressions = loopLetLoopLet.getExpressions();
        assertExpr(expressions, "foo.items", 2, "|org.acme.Foo|.items<loop-element>");
        Expression fooItems = find(expressions, "foo.items");
        assertExpr(expressions, "item.names", 2, "item<loop#" + fooItems.getGeneratedId() + ">.names");
        itemNames = find(expressions, "item.names");
        // Note the 2 hints...
        assertExpr(expressions, "names", 1, "names<set#" + itemNames.getGeneratedId() + "><loop-element>");
        Expression names = find(expressions, "names");
        assertExpr(expressions, "name.toUpperCase", 2, "name<loop#" + names.getGeneratedId() + ">.toUpperCase");
        Expression nameToUpperCase = find(expressions, "name.toUpperCase");
        assertExpr(expressions, "upperCase.length", 2, "upperCase<set#" + nameToUpperCase.getGeneratedId() + ">.length");
        assertEquals(":3:5", loopLetLoopLet.data("foo", new Foo()).render());
    }

    @Test
    public void testInvalidNamespaceExpression() {
        assertParserError("{data: }", ParserError.EMPTY_EXPRESSION,
                "Parser error: empty expression found {data:}", 1);
    }

    @Test
    public void testInvalidVirtualMethod() {
        assertParserError("{foo.baz()(}", ParserError.INVALID_VIRTUAL_METHOD,
                "Parser error: invalid virtual method in {foo.baz()(}", 1);
    }

    @Test
    public void testInvalidBracket() {
        assertParserError("{foo.baz[}", ParserError.INVALID_BRACKET_EXPRESSION,
                "Parser error: invalid bracket notation expression in {foo.baz[}", 1);
    }

    @Test
    public void testInvalidParamDeclaration() {
        assertParserError("{@com.foo }", ParserError.INVALID_PARAM_DECLARATION,
                "Parser error: invalid parameter declaration {@com.foo }", 1);
        assertParserError("{@ com.foo }", ParserError.INVALID_PARAM_DECLARATION,
                "Parser error: invalid parameter declaration {@ com.foo }", 1);
        assertParserError("{@com.foo.Bar bar baz}", ParserError.INVALID_PARAM_DECLARATION,
                "Parser error: invalid parameter declaration {@com.foo.Bar bar baz}", 1);
        assertParserError("{@}", ParserError.INVALID_PARAM_DECLARATION,
                "Parser error: invalid parameter declaration {@}", 1);
        assertParserError("{@\n}", ParserError.INVALID_PARAM_DECLARATION,
                "Parser error: invalid parameter declaration {@\n}", 1);
        assertParserError("{@com.foo.Bar<String baz}", ParserError.INVALID_PARAM_DECLARATION,
                "Parser error: invalid parameter declaration {@com.foo.Bar<String baz}", 1);

        Engine engine = Engine.builder().addDefaultSectionHelpers().build();
        Template template = engine.parse("{@com.foo.Bar<? extends org.acme.Baz, String> bar} {bar.name}");
        Expression bar = find(template.getExpressions(), "bar.name");
        assertEquals("|com.foo.Bar<org.acme.Baz, String>|", bar.getParts().get(0).getTypeInfo());
    }

    @Test
    public void testUserTagVirtualMethodParam() {
        Engine engine = Engine.builder().addDefaults().addValueResolver(new ReflectionValueResolver())
                .addSectionHelper(new UserTagSectionHelper.Factory("form", "form-template")).build();
        engine.putTemplate("form-template", engine.parse("{it}"));
        Template foo = engine.parse("{#form foo.codePointCount(0, foo.length) /}");
        assertEquals("3", foo.data("foo", "foo").render());
    }

    @Test
    public void testInvalidIdentifier() {
        assertParserError("{fo\to}", ParserError.INVALID_IDENTIFIER,
                "Parser error: invalid identifier found [fo\to]", 1);
    }

    @Test
    public void testMandatorySectionParams() {
        assertParserError("{#eval /}", ParserError.MANDATORY_SECTION_PARAMS_MISSING,
                "Parser error: mandatory section parameters not declared for {#eval /}: [template]", 1);
    }

    @Test
    public void testSectionParameterWithNestedSingleQuotationMark() {
        Engine engine = Engine.builder().addDefaults().build();
        assertSectionParams(engine, "{#let id=\"'Foo'\"}", Map.of("id", "\"'Foo'\""));
        assertSectionParams(engine, "{#let id=\"'Foo \"}", Map.of("id", "\"'Foo \""));
        assertSectionParams(engine, "{#let id=\"'Foo ' \"}", Map.of("id", "\"'Foo ' \""));
        assertSectionParams(engine, "{#let id=\"'Foo ' \" bar='baz'}", Map.of("id", "\"'Foo ' \"", "bar", "'baz'"));
        assertSectionParams(engine, "{#let my=bad id=(foo + 1) bar='baz'}",
                Map.of("my", "bad", "id", "(foo + 1)", "bar", "'baz'"));
        assertSectionParams(engine, "{#let id = 'Foo'}", Map.of("id", "'Foo'"));
        assertSectionParams(engine, "{#let id= 'Foo'}", Map.of("id", "'Foo'"));
        assertSectionParams(engine, "{#let my = (bad or not) id=1}", Map.of("my", "(bad or not)", "id", "1"));
        assertSectionParams(engine, "{#let my= (bad or not) id=1}", Map.of("my", "(bad or not)", "id", "1"));
    }

    @Test
    public void testVirtualMethodWithNestedLiteralSeparator() {
        Engine engine = Engine.builder().addDefaults().build();
        List<Part> parts = engine.parse("{foo('Bar \"!')}").findExpression(e -> true).getParts();
        assertVirtualMethodParam(parts.get(0), "foo", "Bar \"!");

        parts = engine.parse("{foo(\"Bar '!\")}").findExpression(e -> true).getParts();
        assertVirtualMethodParam(parts.get(0), "foo", "Bar '!");

        parts = engine.parse("{foo(\"Bar '!\").baz(1)}").findExpression(e -> true).getParts();
        assertVirtualMethodParam(parts.get(0), "foo", "Bar '!");
        assertVirtualMethodParam(parts.get(1), "baz", "1");

        parts = engine.parse("{str:builder('Qute').append(\"is '\").append(\"cool!\")}").findExpression(e -> true).getParts();
        assertVirtualMethodParam(parts.get(0), "builder", "Qute");
        assertVirtualMethodParam(parts.get(1), "append", "is '");
        assertVirtualMethodParam(parts.get(2), "append", "cool!");
    }

    private void assertVirtualMethodParam(Part part, String name, String literal) {
        assertTrue(part.isVirtualMethod());
        assertEquals(name, part.getName());
        assertTrue(part.asVirtualMethod().getParameters().get(0).isLiteral());
        assertEquals(literal, part.asVirtualMethod().getParameters().get(0).getLiteral().toString());
    }

    @Test
    public void testNonLiteralBracketNotation() {
        TemplateException e = assertThrows(TemplateException.class,
                () -> Engine.builder().addDefaults().build().parse("{foo[bar]}", null, "baz"));
        assertNotNull(e.getOrigin());
        assertEquals("Non-literal value [bar] used in bracket notation in expression {foo[bar]} in template [baz:1]",
                e.getMessage());
    }

    private void assertSectionParams(Engine engine, String content, Map<String, String> expectedParams) {
        Template template = engine.parse(content);
        SectionNode node = template.findNodes(n -> n.isSection() && n.asSection().name.equals("let")).iterator().next()
                .asSection();
        Map<String, String> params = node.getBlocks().get(0).parameters;
        assertEquals(expectedParams, params);
    }

    public static class Foo {

        public List<Item> getItems() {
            return Collections.singletonList(new Item());
        }

    }

    public static class Item {

        public List<String> getNames() {
            return Arrays.asList("foo", "bzink");
        }

    }

    static void assertParserError(String template, ErrorCode code, String message, int line) {
        Engine engine = Engine.builder().addDefaultSectionHelpers().addSectionHelper(new EvalSectionHelper.Factory()).build();
        try {
            engine.parse(template);
            fail("No parser error found");
        } catch (TemplateException expected) {
            assertEquals(code, expected.getCode());
            assertNotNull(expected.getOrigin());
            assertEquals(line, expected.getOrigin().getLine(), "Wrong line");
            assertEquals(message, expected.getMessage());
        }
    }

    private void assertExpr(List<Expression> expressions, String value, int parts, String typeInfo) {
        Expression expr = find(expressions, value);
        assertEquals(parts, expr.getParts().size());
        assertEquals(typeInfo,
                expr.collectTypeInfo());
    }

    private Expression find(List<Expression> expressions, String val) {
        return expressions.stream().filter(e -> e.toOriginalString().equals(val)).findAny().get();
    }

    private void assertParams(String content, String... expectedParams) {
        class Dummy implements ErrorInitializer, WithOrigin {
            @Override
            public Origin getOrigin() {
                return null;
            }

            @Override
            public Builder error(String message) {
                return TemplateException.builder().message(message);
            }
        }
        Iterator<String> iter = Parser.splitSectionParams(content, new Dummy());
        List<String> params = new ArrayList<>();
        while (iter.hasNext()) {
            params.add(iter.next());
        }
        assertTrue(params.containsAll(Arrays.asList(expectedParams)),
                params + " should contain " + Arrays.toString(expectedParams));
    }

}
