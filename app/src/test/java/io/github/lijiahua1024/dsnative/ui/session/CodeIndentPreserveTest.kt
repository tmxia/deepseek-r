package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import io.github.lijiahua1024.dsnative.data.stripProjectName
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.parser.Parser
import org.junit.Test

/**
 * 代码块前导缩进回归校验：围栏代码经过「清洗 → commonmark 解析 → 高亮」全链路后，
 * 各语言（含未注册回退通用正则的语言）行首空格 / tab 必须原样保留，层级不得被折叠。
 * 颜色仅作占位，只校验原文与前导空白不丢失，不绑定具体 hex。
 */
class CodeIndentPreserveTest {

    private fun testColors() = CodeColors(
        plain = Color(0xFF111111), comment = Color(0xFF222222),
        keyword = Color(0xFF333333), function = Color(0xFF444444),
        string = Color(0xFF555555), number = Color(0xFF666666),
        boolean = Color(0xFF777777), property = Color(0xFF888888),
        className = Color(0xFF999999),
    )

    private fun leadingSpaces(s: String) = s.takeWhile { it == ' ' }.length

    private val cases = linkedMapOf(
        "yaml" to """name: x
on:
  push:
    branches:
      - main""",
        "json" to """{
  "a": 1,
  "b": {
    "c": 2
  }
}""",
        "bash" to """#!/bin/sh
set -e
if [ -x x ]; then
  echo hi
  ls -l
fi""",
        "python" to """def f(x):
    if x:
        return x
    return 0""",
        "js" to """function f(x) {
  if (x) {
    return x;
  }
}""",
        "go" to """package main
func f(x int) {
  if x {
    return
  }
}""",
        "java" to """class A {
  void f() {
    if (true) {
      g();
    }
  }
}""",
        "c" to """int f(int x) {
  if (x) {
    return x;
  }
  return 0;
}""",
        "rust" to """fn f(x: i32) {
  if x > 0 {
    return;
  }
}""",
        "sql" to """SELECT * FROM t
WHERE a = 1
  AND b = 2""",
        "xml" to """<root>
  <a>
    <b/>
  </a>
</root>""",
        "dockerfile" to """FROM alpine
RUN apk add \
    curl
COPY . /app""",
        "kotlin" to """fun f(x: Int) {
  if (x > 0) {
    return
  }
}""",
        "" to """if true:
    do()""",
    )

    private fun highlight(code: String, lang: String): AnnotatedString {
        val cc = testColors()
        return when (lang) {
            "yaml", "yml" -> highlightYaml(code, cc)
            "json" -> highlightJson(code, cc)
            else -> highlightByEngine(code, lang, cc) ?: highlightGeneric(code, cc)
        }
    }

    @Test
    fun highlightPreservesOriginalTextAndLeadingSpaces() {
        val problems = mutableListOf<String>()
        for ((lang, code) in cases) {
            val ann = highlight(code, lang)
            if (ann.text != code) {
                problems.add("[$lang] text mismatch\n--- in:\n$code\n--- out:\n${ann.text}")
                continue
            }
            val inLead = code.split('\n').map { leadingSpaces(it) }
            val outLead = ann.text.split('\n').map { leadingSpaces(it) }
            if (inLead != outLead) {
                problems.add("[$lang] leading in=$inLead out=$outLead")
            }
        }
        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n\n"))
    }

    private val mdParser = Parser.builder().build()

    private fun fencedLiteral(md: String): String? {
        val doc = mdParser.parse(stripProjectName(md))
        var n: Node? = doc.firstChild
        while (n != null) {
            if (n is FencedCodeBlock) return n.literal
            n = n.next
        }
        return null
    }

    @Test
    fun stripAndParsePreserveLeadingSpacesForEveryLanguage() {
        val problems = mutableListOf<String>()
        for ((lang, code) in cases) {
            val lit = fencedLiteral("```$lang\n$code\n```")
            if (lit == null) { problems.add("[$lang] not parsed as fenced block"); continue }
            val inLead = code.split('\n').map { leadingSpaces(it) }
            val outLead = lit.trimEnd('\n').split('\n').map { leadingSpaces(it) }
            if (inLead != outLead) {
                problems.add("[$lang] leading in=$inLead out=$outLead\nlit=\n$lit")
            }
        }
        if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n\n"))
    }

    @Test
    fun tabIndentInsideFenceIsPreserved() {
        val code = "name: x\non:\n\twatch:\n\t\ttypes: started"
        val lit = fencedLiteral("```yaml\n$code\n```")
        checkNotNull(lit)
        check(lit.contains("\n\twatch:")) { "tab indent lost: $lit" }
        check(lit.contains("\n\t\ttypes:")) { "double tab lost: $lit" }
    }
}
