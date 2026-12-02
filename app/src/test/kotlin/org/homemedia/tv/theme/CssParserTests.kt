package org.homemedia.tv.theme

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.homemedia.tv.theme.css.CssParser

class CssParserTests : FunSpec({
	test("parses imports, rules, important flags and selector lists") {
		val sheet = CssParser.parse(
			"""
			/* comment with { braces } */
			@import url("https://example.com/a.css");
			@import 'https://example.com/b.css';
			:root { --x: #fff; --y : 1px }
			.a, .b  .c { color: red !important; background: url("data:x;y") }
			""".trimIndent()
		)
		sheet.imports shouldBe listOf("https://example.com/a.css", "https://example.com/b.css")
		sheet.rules shouldHaveSize 2
		sheet.rules[0].declarations.map { it.property to it.value } shouldBe listOf("--x" to "#fff", "--y" to "1px")
		sheet.rules[1].selectors shouldBe listOf(".a", ".b .c")
		sheet.rules[1].declarations[0].important shouldBe true
		sheet.rules[1].declarations[1].value shouldBe "url(\"data:x;y\")"
	}

	test("skips @media, @keyframes and nested blocks") {
		val sheet = CssParser.parse(
			"""
			@keyframes k { 0% { opacity: 0 } 100% { opacity: 1 } }
			@media (max-width: 10em) { .a { color: red } }
			.b { color: blue }
			""".trimIndent()
		)
		sheet.rules shouldHaveSize 1
		sheet.rules[0].selectors shouldBe listOf(".b")
	}

	test("malformed CSS never throws and keeps what it can") {
		val inputs = listOf(
			"", "}}}}", "{{{{", ".a { color: red", ".a { color }", "@import", "@media {", "/* open comment",
			".a { : x; ;; color: red }", "\"unterminated", ".a{color:red}}}.b{color:blue}", "\u0000￿",
			".a{--x:var(--x)}", "a".repeat(100_000),
		)
		for (input in inputs) CssParser.parse(input)
		CssParser.parse(".a{color:red}}}.b{color:blue}").rules.map { it.selectors[0] } shouldBe listOf(".a", ".b")
		CssParser.parse(".a { : x; ;; color: red }").rules[0].declarations.map { it.property } shouldBe listOf("color")
	}

	test("real server CSS fixture parses with both imports and the brand logo") {
		val sheet = CssParser.parse(ThemeTestSupport.fixture("branding-custom.css"))
		sheet.imports[0] shouldStartWith "https://cdn.jsdelivr.net/gh/kingchenc/JellyThemes"
		sheet.imports shouldContain "https://fonts.googleapis.com/css2?family=Inter:wght@400;600;700;800&display=swap"
		val root = sheet.rules.filter { ":root" in it.selectors }.flatMap { it.declarations }.map { it.property }
		root shouldContain "--jt-accent"
		root shouldContain "--jt-logo"
		root shouldContain "--jt-footer"
	}

	test("nebula fixture parses") {
		val sheet = CssParser.parse(ThemeTestSupport.fixture("nebula.css"))
		val root = sheet.rules.filter { ":root" in it.selectors }.flatMap { it.declarations }.map { it.property }
		root shouldContain "--jt-bg-1"
		root shouldContain "--jt-page-bg"
	}
})
