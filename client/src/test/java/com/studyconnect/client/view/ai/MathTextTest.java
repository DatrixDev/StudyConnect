package com.studyconnect.client.view.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

class MathTextTest {
    @Test
    void commonFormulasBecomeReadableUnicode() {
        assertEquals("x = (-b ± √(b² - 4ac))/(2a)",
                MathText.toUnicode("x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}"));
        assertEquals("E = mc²", MathText.toUnicode("E = mc^2"));
        assertEquals("aₙ₊₁ = 2aₙ", MathText.toUnicode("a_{n+1} = 2a_n"));
        assertEquals("∑ᵢ₌₁ⁿ i = n(n+1)/2", MathText.toUnicode("\\sum_{i=1}^{n} i = \\frac{n(n+1)}{2}"));
        assertEquals("∫₀^∞ e^(-x²) dx = √π/2", MathText.toUnicode("\\int_0^\\infty e^{-x^2}\\,dx = \\frac{\\sqrt{\\pi}}{2}"));
        assertEquals("lim_(x → 0) (sin x)/x = 1", MathText.toUnicode("\\lim_{x \\to 0} \\frac{\\sin x}{x} = 1"));
        assertEquals("∀ ε > 0, ∃ δ > 0", MathText.toUnicode("\\forall \\varepsilon > 0, \\exists \\delta > 0"));
        assertEquals("A ⊆ ℝ, | A | ≤ 30°", MathText.toUnicode("A \\subseteq \\mathbb{R}, \\left| A \\right| \\le 30^\\circ"));
        assertEquals("f′(x) = cos x", MathText.toUnicode("f^{\\prime}(x) = \\cos x"));
        assertEquals("C(n, k) = n!/(k!(n-k)!)", MathText.toUnicode("\\binom{n}{k} = \\frac{n!}{k!(n-k)!}"));
        assertEquals("³√8 = 2", MathText.toUnicode("\\sqrt[3]{8} = 2"));
        assertEquals("v⃗ · w⃗ = 0 nếu vuông góc", MathText.toUnicode("\\vec{v} \\cdot \\vec{w} = 0 \\text{ nếu vuông góc}"));
    }

    @Test
    void unknownCommandsKeepTheirNameAndMalformedInputIsSafe() {
        assertEquals("foo(x)", MathText.toUnicode("\\foo(x)"));
        assertEquals("a/b", MathText.toUnicode("\\frac{a}{b"));
        assertEquals("x^y", MathText.toUnicode("x^y"));
        assertEquals("", MathText.toUnicode(null));
        assertEquals("", MathText.toUnicode("\\"));
        assertEquals("1 2\n3 4", MathText.toUnicode("\\begin{matrix} 1 & 2 \\\\ 3 & 4 \\end{matrix}"));
        String deep = "{".repeat(50_000) + "x" + "}".repeat(50_000);
        String result = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> MathText.toUnicode(deep));
        assertTrue(result.length() < 100, "Nội dung lồng quá sâu bị bỏ qua, không tràn ngăn xếp");
    }
}
