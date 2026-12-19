package com.studyconnect.client.view.ai;

import java.util.Map;
import java.util.Set;

/**
 * Chuyển phần LaTeX hay gặp trong câu trả lời AI ({@code \frac}, {@code \sqrt}, chỉ số trên/dưới, chữ Hy Lạp,
 * toán tử…) thành chữ Unicode để {@code JEditorPane} hiển thị được: Swing không dựng được LaTeX và dự án không thêm
 * thư viện chỉ cho việc này.
 *
 * <p>Kết quả là chữ thuần (người gọi tự escape HTML). Lệnh không biết được giữ nguyên tên (bỏ dấu {@code \}),
 * nên công thức lạ vẫn đọc được thay vì bị mất. Độ dài và độ sâu ngoặc có giới hạn để nội dung bất thường do model
 * sinh ra không làm treo giao diện.
 */
final class MathText {
    static final int MAX_CHARS = 4_000;
    private static final int MAX_DEPTH = 24;

    private static final String SUPER_FROM = "0123456789+-=()ni";
    private static final String SUPER_TO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ";
    private static final String SUB_FROM = "0123456789+-=()aeoxhklmnpstijruv";
    private static final String SUB_TO = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₒₓₕₖₗₘₙₚₛₜᵢⱼᵣᵤᵥ";

    private static final Map<String, String> SYMBOLS = Map.ofEntries(
            Map.entry("alpha", "α"), Map.entry("beta", "β"), Map.entry("gamma", "γ"), Map.entry("delta", "δ"),
            Map.entry("epsilon", "ε"), Map.entry("varepsilon", "ε"), Map.entry("zeta", "ζ"), Map.entry("eta", "η"),
            Map.entry("theta", "θ"), Map.entry("vartheta", "ϑ"), Map.entry("iota", "ι"), Map.entry("kappa", "κ"),
            Map.entry("lambda", "λ"), Map.entry("mu", "μ"), Map.entry("nu", "ν"), Map.entry("xi", "ξ"),
            Map.entry("pi", "π"), Map.entry("rho", "ρ"), Map.entry("sigma", "σ"), Map.entry("tau", "τ"),
            Map.entry("upsilon", "υ"), Map.entry("phi", "φ"), Map.entry("varphi", "φ"), Map.entry("chi", "χ"),
            Map.entry("psi", "ψ"), Map.entry("omega", "ω"), Map.entry("Gamma", "Γ"), Map.entry("Delta", "Δ"),
            Map.entry("Theta", "Θ"), Map.entry("Lambda", "Λ"), Map.entry("Xi", "Ξ"), Map.entry("Pi", "Π"),
            Map.entry("Sigma", "Σ"), Map.entry("Phi", "Φ"), Map.entry("Psi", "Ψ"), Map.entry("Omega", "Ω"),
            Map.entry("times", "×"), Map.entry("cdot", "·"), Map.entry("div", "÷"), Map.entry("pm", "±"),
            Map.entry("mp", "∓"), Map.entry("le", "≤"), Map.entry("leq", "≤"), Map.entry("ge", "≥"),
            Map.entry("geq", "≥"), Map.entry("ne", "≠"), Map.entry("neq", "≠"), Map.entry("approx", "≈"),
            Map.entry("equiv", "≡"), Map.entry("sim", "∼"), Map.entry("simeq", "≃"), Map.entry("cong", "≅"),
            Map.entry("propto", "∝"), Map.entry("ll", "≪"), Map.entry("gg", "≫"), Map.entry("infty", "∞"),
            Map.entry("partial", "∂"), Map.entry("nabla", "∇"), Map.entry("sum", "∑"), Map.entry("prod", "∏"),
            Map.entry("int", "∫"), Map.entry("iint", "∬"), Map.entry("iiint", "∭"), Map.entry("oint", "∮"),
            Map.entry("to", "→"), Map.entry("rightarrow", "→"), Map.entry("leftarrow", "←"),
            Map.entry("gets", "←"), Map.entry("Rightarrow", "⇒"), Map.entry("implies", "⇒"),
            Map.entry("Leftarrow", "⇐"), Map.entry("Leftrightarrow", "⇔"), Map.entry("iff", "⇔"),
            Map.entry("leftrightarrow", "↔"), Map.entry("mapsto", "↦"), Map.entry("uparrow", "↑"),
            Map.entry("downarrow", "↓"), Map.entry("in", "∈"), Map.entry("notin", "∉"), Map.entry("ni", "∋"),
            Map.entry("subset", "⊂"), Map.entry("subseteq", "⊆"), Map.entry("supset", "⊃"),
            Map.entry("supseteq", "⊇"), Map.entry("cup", "∪"), Map.entry("cap", "∩"), Map.entry("setminus", "∖"),
            Map.entry("emptyset", "∅"), Map.entry("varnothing", "∅"), Map.entry("forall", "∀"),
            Map.entry("exists", "∃"), Map.entry("neg", "¬"), Map.entry("lnot", "¬"), Map.entry("land", "∧"),
            Map.entry("lor", "∨"), Map.entry("wedge", "∧"), Map.entry("vee", "∨"), Map.entry("oplus", "⊕"),
            Map.entry("otimes", "⊗"), Map.entry("circ", "∘"), Map.entry("bullet", "•"), Map.entry("degree", "°"),
            Map.entry("angle", "∠"), Map.entry("perp", "⊥"), Map.entry("parallel", "∥"), Map.entry("mid", "∣"),
            Map.entry("ldots", "…"), Map.entry("dots", "…"), Map.entry("cdots", "⋯"), Map.entry("vdots", "⋮"),
            Map.entry("ddots", "⋱"), Map.entry("prime", "′"), Map.entry("hbar", "ℏ"), Map.entry("ell", "ℓ"),
            Map.entry("Re", "ℜ"), Map.entry("Im", "ℑ"), Map.entry("aleph", "ℵ"), Map.entry("langle", "⟨"),
            Map.entry("rangle", "⟩"), Map.entry("lfloor", "⌊"), Map.entry("rfloor", "⌋"), Map.entry("lceil", "⌈"),
            Map.entry("rceil", "⌉"), Map.entry("vert", "|"), Map.entry("Vert", "‖"), Map.entry("lvert", "|"),
            Map.entry("rvert", "|"), Map.entry("quad", "  "), Map.entry("qquad", "    "), Map.entry("triangle", "△"),
            Map.entry("star", "⋆"), Map.entry("therefore", "∴"), Map.entry("because", "∵"));

    private static final Set<String> FUNCTIONS = Set.of("sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos",
            "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "lim", "max", "min", "sup", "inf", "det", "gcd",
            "lcm", "deg", "dim", "ker", "arg", "mod", "bmod", "Pr");
    private static final Set<String> TEXT = Set.of("text", "textrm", "textnormal", "mathrm", "mathbf", "mathit",
            "mathsf", "mathtt", "mathcal", "mathscr", "mathfrak", "textbf", "textit", "operatorname", "boldsymbol",
            "mbox", "hbox", "pmb");
    private static final Set<String> SIZING = Set.of("left", "right", "big", "Big", "bigg", "Bigg", "bigl", "bigr",
            "Bigl", "Bigr", "biggl", "biggr", "middle", "displaystyle", "textstyle", "scriptstyle", "limits",
            "nolimits");

    private final String source;
    private int position;
    private int depth;

    private MathText(String source) {
        this.source = source;
    }

    /** Công thức LaTeX (không gồm dấu $) → chữ Unicode; null hoặc rỗng → rỗng. */
    static String toUnicode(String latex) {
        if (latex == null || latex.isBlank()) return "";
        String input = latex.length() > MAX_CHARS ? latex.substring(0, MAX_CHARS) : latex;
        String result = new MathText(input).parseUntil((char) 0);
        return result.replaceAll("[ \\t]+", " ").replaceAll(" ?\n ?", "\n").strip();
    }

    private String parseUntil(char closing) {
        StringBuilder out = new StringBuilder();
        depth++;
        try {
            while (position < source.length()) {
                char c = source.charAt(position);
                if (closing != 0 && c == closing) {
                    position++;
                    return out.toString();
                }
                switch (c) {
                    case '\\' -> out.append(command());
                    case '^', '_' -> {
                        position++;
                        String argument = argument();
                        out.append(c == '^' ? superscript(argument) : subscript(argument));
                    }
                    case '{' -> {
                        position++;
                        out.append(group());
                    }
                    case '}' -> position++; // ngoặc thừa
                    case '&', '~', '\n', '\r' -> { // xuống dòng trong nguồn chỉ là khoảng trắng; ngắt dòng dùng \\
                        position++;
                        out.append(' ');
                    }
                    default -> {
                        out.append(c);
                        position++;
                    }
                }
            }
            return out.toString();
        } finally {
            depth--;
        }
    }

    /** Nội dung trong {...}; vị trí đang ở ngay sau dấu {. Quá sâu thì bỏ qua cả nhóm. */
    private String group() {
        if (depth < MAX_DEPTH) return parseUntil('}');
        int open = 1;
        while (position < source.length() && open > 0) {
            char c = source.charAt(position++);
            if (c == '{') open++;
            else if (c == '}') open--;
        }
        return "…";
    }

    private String argument() {
        while (position < source.length() && source.charAt(position) == ' ') position++;
        if (position >= source.length()) return "";
        char c = source.charAt(position);
        if (c == '{') {
            position++;
            return group();
        }
        if (c == '\\') return command();
        position++;
        return String.valueOf(c);
    }

    private String optionalArgument() {
        int saved = position;
        while (position < source.length() && source.charAt(position) == ' ') position++;
        if (position < source.length() && source.charAt(position) == '[' && depth < MAX_DEPTH) {
            position++;
            return parseUntil(']');
        }
        position = saved;
        return "";
    }

    private String command() {
        position++; // bỏ dấu \
        if (position >= source.length()) return "";
        char first = source.charAt(position);
        if (!Character.isLetter(first)) {
            position++;
            return switch (first) {
                case '\\' -> "\n";
                case ',', ';', ':', ' ' -> " ";
                case '!' -> "";
                case '|' -> "‖";
                default -> String.valueOf(first); // \{ \} \% \$ \# \_ \&
            };
        }
        int start = position;
        while (position < source.length() && Character.isLetter(source.charAt(position))) position++;
        String name = source.substring(start, position);
        switch (name) {
            case "frac", "dfrac", "tfrac", "cfrac" -> {
                String numerator = argument();
                String denominator = argument();
                return wrap(numerator, false) + "/" + wrap(denominator, true);
            }
            case "binom", "dbinom", "tbinom" -> {
                String n = argument();
                String k = argument();
                return "C(" + n + ", " + k + ")";
            }
            case "sqrt" -> {
                String index = optionalArgument();
                String radicand = argument();
                return (index.isEmpty() ? "" : superscript(index)) + "√" + wrap(radicand, true);
            }
            case "mathbb" -> {
                String value = argument();
                return switch (value) {
                    case "R" -> "ℝ";
                    case "N" -> "ℕ";
                    case "Z" -> "ℤ";
                    case "Q" -> "ℚ";
                    case "C" -> "ℂ";
                    case "P" -> "ℙ";
                    default -> value;
                };
            }
            case "overline", "bar" -> {
                return combine(argument(), '\u0305');
            }
            case "underline" -> {
                return combine(argument(), '\u0332');
            }
            case "hat", "widehat" -> {
                return combine(argument(), '\u0302');
            }
            case "tilde", "widetilde" -> {
                return combine(argument(), '\u0303');
            }
            case "vec", "overrightarrow" -> {
                return combine(argument(), '\u20D7');
            }
            case "dot" -> {
                return combine(argument(), '\u0307');
            }
            case "ddot" -> {
                return combine(argument(), '\u0308');
            }
            case "begin", "end" -> {
                String environment = argument();
                if ("begin".equals(name) && ("array".equals(environment) || "tabular".equals(environment))) {
                    argument(); // bỏ khai báo cột
                }
                return "end".equals(name) ? " " : "";
            }
            default -> {
                if (TEXT.contains(name)) return argument();
                if (SIZING.contains(name)) {
                    if (position < source.length() && source.charAt(position) == '.') position++; // \left. \right.
                    return "";
                }
                if (FUNCTIONS.contains(name)) return name;
                String symbol = SYMBOLS.get(name);
                return symbol != null ? symbol : name;
            }
        }
    }

    /**
     * Thêm ngoặc khi cần để "a/2b" không bị đọc thành (a/2)·b. Tử số chỉ cần ngoặc khi có phép toán hoặc khoảng
     * trắng ở ngoài ngoặc ("n(n+1)/2" giữ nguyên); mẫu số và căn (strict) chỉ bỏ ngoặc khi là số hoặc một ký tự.
     */
    private static String wrap(String value, boolean strict) {
        String trimmed = value.strip();
        if (trimmed.length() <= 1 || trimmed.matches("[\\p{N}.,]+")) return trimmed;
        if (trimmed.startsWith("(") && trimmed.endsWith(")") && balancedInside(trimmed)) return trimmed;
        if (!strict && !hasTopLevelOperator(trimmed)) return trimmed;
        return "(" + trimmed + ")";
    }

    private static boolean hasTopLevelOperator(String value) {
        int open = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '(' || c == '[') open++;
            else if (c == ')' || c == ']') open--;
            else if (open == 0 && " +-±∓=<>≤≥≠·×÷/".indexOf(c) >= 0) return true;
        }
        return false;
    }

    /** "(a)(b)" không được coi là đã có ngoặc bao ngoài. */
    private static boolean balancedInside(String value) {
        int open = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '(') open++;
            else if (c == ')') open--;
            if (open == 0 && i < value.length() - 1) return false;
        }
        return open == 0;
    }

    private static String superscript(String value) {
        String text = value.strip();
        if (text.isEmpty()) return "";
        if (text.equals("∘") || text.equals("°")) return "°";
        if (text.chars().allMatch(c -> c == '′')) return text;
        String mapped = map(text, SUPER_FROM, SUPER_TO);
        if (mapped != null) return mapped;
        return text.length() == 1 ? "^" + text : "^(" + text + ")";
    }

    private static String subscript(String value) {
        String text = value.strip();
        if (text.isEmpty()) return "";
        String mapped = map(text, SUB_FROM, SUB_TO);
        if (mapped != null) return mapped;
        return text.length() == 1 ? "_" + text : "_(" + text + ")";
    }

    private static String map(String text, String from, String to) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            int index = from.indexOf(text.charAt(i));
            if (index < 0) return null;
            out.append(to.charAt(index));
        }
        return out.toString();
    }

    private static String combine(String value, char mark) {
        StringBuilder out = new StringBuilder(value.length() * 2);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            out.append(c);
            if (!Character.isWhitespace(c)) out.append(mark);
        }
        return out.toString();
    }
}
