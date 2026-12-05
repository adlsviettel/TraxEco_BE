package com.trax.eco.scoring;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Safe, robust recursive-descent expression evaluator for QC scoring formulas.
 * Supports:
 * - Arithmetic (+, -, *, /, %)
 * - Comparisons (<, <=, >, >=, =, ==, !=, <>)
 * - Logical operators (AND, OR, NOT, &&, ||, !)
 * - Functions: IF(cond, a, b), MIN(a, b, ...), MAX(a, b, ...), ROUND(x, [decimals]), ABS(x), CEILING(x), FLOOR(x)
 * - Custom functions via FunctionResolver: e.g. D("DF001"), DP("DF001")
 * - Case-insensitive variable lookup
 * - String literals in double or single quotes
 */
public class ExpressionEvaluator {

    public interface FunctionResolver {
        Object resolve(String name, List<Object> args);
    }

    public static class EvaluationException extends RuntimeException {
        public EvaluationException(String message) {
            super(message);
        }
    }

    private enum TokenType {
        NUMBER, STRING, IDENTIFIER,
        PLUS, MINUS, STAR, SLASH, PERCENT,
        EQ, NEQ, LT, LTE, GT, GTE,
        AND, OR, NOT,
        LPAREN, RPAREN, COMMA,
        EOF
    }

    private static class Token {
        final TokenType type;
        final String text;
        final int pos;

        Token(TokenType type, String text, int pos) {
            this.type = type;
            this.text = text;
            this.pos = pos;
        }

        @Override
        public String toString() {
            return type + (text != null ? "(" + text + ")" : "") + "@" + pos;
        }
    }

    private static class Lexer {
        private final String input;
        private int pos = 0;
        private final int len;

        Lexer(String input) {
            this.input = input == null ? "" : input;
            this.len = this.input.length();
        }

        List<Token> tokenize() {
            List<Token> tokens = new ArrayList<>();
            while (pos < len) {
                char c = input.charAt(pos);
                if (Character.isWhitespace(c)) {
                    pos++;
                    continue;
                }
                int start = pos;
                if (Character.isDigit(c) || (c == '.' && pos + 1 < len && Character.isDigit(input.charAt(pos + 1)))) {
                    tokens.add(readNumber());
                } else if (c == '"' || c == '\'') {
                    tokens.add(readString(c));
                } else if (Character.isLetter(c) || c == '_' || c == '$') {
                    tokens.add(readIdentifier());
                } else {
                    pos++;
                    switch (c) {
                        case '+': tokens.add(new Token(TokenType.PLUS, "+", start)); break;
                        case '-': tokens.add(new Token(TokenType.MINUS, "-", start)); break;
                        case '*': tokens.add(new Token(TokenType.STAR, "*", start)); break;
                        case '/': tokens.add(new Token(TokenType.SLASH, "/", start)); break;
                        case '%': tokens.add(new Token(TokenType.PERCENT, "%", start)); break;
                        case '(': tokens.add(new Token(TokenType.LPAREN, "(", start)); break;
                        case ')': tokens.add(new Token(TokenType.RPAREN, ")", start)); break;
                        case ',': tokens.add(new Token(TokenType.COMMA, ",", start)); break;
                        case '=':
                            if (pos < len && input.charAt(pos) == '=') {
                                pos++;
                                tokens.add(new Token(TokenType.EQ, "==", start));
                            } else {
                                tokens.add(new Token(TokenType.EQ, "=", start));
                            }
                            break;
                        case '!':
                            if (pos < len && input.charAt(pos) == '=') {
                                pos++;
                                tokens.add(new Token(TokenType.NEQ, "!=", start));
                            } else {
                                tokens.add(new Token(TokenType.NOT, "!", start));
                            }
                            break;
                        case '<':
                            if (pos < len && input.charAt(pos) == '=') {
                                pos++;
                                tokens.add(new Token(TokenType.LTE, "<=", start));
                            } else if (pos < len && input.charAt(pos) == '>') {
                                pos++;
                                tokens.add(new Token(TokenType.NEQ, "<>", start));
                            } else {
                                tokens.add(new Token(TokenType.LT, "<", start));
                            }
                            break;
                        case '>':
                            if (pos < len && input.charAt(pos) == '=') {
                                pos++;
                                tokens.add(new Token(TokenType.GTE, ">=", start));
                            } else {
                                tokens.add(new Token(TokenType.GT, ">", start));
                            }
                            break;
                        case '&':
                            if (pos < len && input.charAt(pos) == '&') {
                                pos++;
                                tokens.add(new Token(TokenType.AND, "&&", start));
                            } else {
                                throw new EvaluationException("Ký tự không hợp lệ '&' tại vị trí " + start + ". Dùng 'AND' hoặc '&&'.");
                            }
                            break;
                        case '|':
                            if (pos < len && input.charAt(pos) == '|') {
                                pos++;
                                tokens.add(new Token(TokenType.OR, "||", start));
                            } else {
                                throw new EvaluationException("Ký tự không hợp lệ '|' tại vị trí " + start + ". Dùng 'OR' hoặc '||'.");
                            }
                            break;
                        default:
                            throw new EvaluationException("Ký tự không hợp lệ '" + c + "' tại vị trí " + start);
                    }
                }
            }
            tokens.add(new Token(TokenType.EOF, "", len));
            return tokens;
        }

        private Token readNumber() {
            int start = pos;
            boolean seenDot = false;
            while (pos < len) {
                char c = input.charAt(pos);
                if (Character.isDigit(c)) {
                    pos++;
                } else if (c == '.' && !seenDot) {
                    seenDot = true;
                    pos++;
                } else {
                    break;
                }
            }
            return new Token(TokenType.NUMBER, input.substring(start, pos), start);
        }

        private Token readString(char quote) {
            int start = pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < len) {
                char c = input.charAt(pos++);
                if (c == quote) {
                    return new Token(TokenType.STRING, sb.toString(), start);
                }
                if (c == '\\' && pos < len) {
                    c = input.charAt(pos++);
                }
                sb.append(c);
            }
            throw new EvaluationException("Chuỗi ký tự không đóng ngoặc kép tại vị trí " + start);
        }

        private Token readIdentifier() {
            int start = pos;
            while (pos < len) {
                char c = input.charAt(pos);
                if (Character.isLetterOrDigit(c) || c == '_' || c == '$') {
                    pos++;
                } else {
                    break;
                }
            }
            String text = input.substring(start, pos);
            String upper = text.toUpperCase(Locale.ROOT);
            if ("AND".equals(upper)) return new Token(TokenType.AND, text, start);
            if ("OR".equals(upper)) return new Token(TokenType.OR, text, start);
            if ("NOT".equals(upper)) return new Token(TokenType.NOT, text, start);
            return new Token(TokenType.IDENTIFIER, text, start);
        }
    }

    private final List<Token> tokens;
    private int cur = 0;
    private final Map<String, Object> variables;
    private final FunctionResolver functionResolver;

    public ExpressionEvaluator(String expression, Map<String, Object> variables, FunctionResolver functionResolver) {
        this.tokens = new Lexer(expression).tokenize();
        this.variables = new HashMap<>();
        if (variables != null) {
            for (Map.Entry<String, Object> e : variables.entrySet()) {
                if (e.getKey() != null) {
                    this.variables.put(e.getKey().toUpperCase(Locale.ROOT), e.getValue());
                }
            }
        }
        this.functionResolver = functionResolver;
    }

    public static Object evaluate(String expression, Map<String, Object> variables, FunctionResolver resolver) {
        if (expression == null || expression.trim().isEmpty()) {
            return null;
        }
        return new ExpressionEvaluator(expression, variables, resolver).parse();
    }

    public static void validateSyntax(String expression) {
        if (expression == null || expression.trim().isEmpty()) {
            throw new EvaluationException("Biểu thức không được để trống");
        }
        evaluate(expression, Collections.emptyMap(), (name, args) -> 0.0);
    }

    public Object parse() {
        cur = 0;
        Object result = parseOr();
        if (peek().type != TokenType.EOF) {
            throw new EvaluationException("Cú pháp dư thừa gần '" + peek().text + "' tại vị trí " + peek().pos);
        }
        return result;
    }

    private Token peek() {
        return tokens.get(cur);
    }

    private Token advance() {
        Token t = tokens.get(cur);
        if (cur < tokens.size() - 1) cur++;
        return t;
    }

    private boolean match(TokenType... types) {
        for (TokenType type : types) {
            if (peek().type == type) {
                advance();
                return true;
            }
        }
        return false;
    }

    // OR
    private Object parseOr() {
        Object left = parseAnd();
        while (peek().type == TokenType.OR) {
            advance();
            Object right = parseAnd();
            left = toBool(left) || toBool(right);
        }
        return left;
    }

    // AND
    private Object parseAnd() {
        Object left = parseEquality();
        while (peek().type == TokenType.AND) {
            advance();
            Object right = parseEquality();
            left = toBool(left) && toBool(right);
        }
        return left;
    }

    // Equality: =, ==, !=, <>
    private Object parseEquality() {
        Object left = parseComparison();
        while (peek().type == TokenType.EQ || peek().type == TokenType.NEQ) {
            Token op = advance();
            Object right = parseComparison();
            boolean eq = compareEquals(left, right);
            left = (op.type == TokenType.EQ) ? eq : !eq;
        }
        return left;
    }

    // Comparison: <, <=, >, >=
    private Object parseComparison() {
        Object left = parseAdditive();
        while (peek().type == TokenType.LT || peek().type == TokenType.LTE ||
               peek().type == TokenType.GT || peek().type == TokenType.GTE) {
            Token op = advance();
            Object right = parseAdditive();
            double l = toDouble(left);
            double r = toDouble(right);
            switch (op.type) {
                case LT: left = l < r; break;
                case LTE: left = l <= r; break;
                case GT: left = l > r; break;
                case GTE: left = l >= r; break;
                default: break;
            }
        }
        return left;
    }

    // Additive: +, -
    private Object parseAdditive() {
        Object left = parseMultiplicative();
        while (peek().type == TokenType.PLUS || peek().type == TokenType.MINUS) {
            Token op = advance();
            Object right = parseMultiplicative();
            double l = toDouble(left);
            double r = toDouble(right);
            left = (op.type == TokenType.PLUS) ? (l + r) : (l - r);
        }
        return left;
    }

    // Multiplicative: *, /, %
    private Object parseMultiplicative() {
        Object left = parseUnary();
        while (peek().type == TokenType.STAR || peek().type == TokenType.SLASH || peek().type == TokenType.PERCENT) {
            Token op = advance();
            Object right = parseUnary();
            double l = toDouble(left);
            double r = toDouble(right);
            if (op.type == TokenType.STAR) {
                left = l * r;
            } else if (op.type == TokenType.SLASH) {
                if (r == 0.0) {
                    left = 0.0; // safe division by zero returns 0.0
                } else {
                    left = l / r;
                }
            } else {
                left = (r == 0.0) ? 0.0 : (l % r);
            }
        }
        return left;
    }

    // Unary: +, -, NOT, !
    private Object parseUnary() {
        if (peek().type == TokenType.MINUS) {
            advance();
            return -toDouble(parseUnary());
        }
        if (peek().type == TokenType.PLUS) {
            advance();
            return toDouble(parseUnary());
        }
        if (peek().type == TokenType.NOT) {
            advance();
            return !toBool(parseUnary());
        }
        return parsePrimary();
    }

    // Primary: Number, String, Function, Variable, (Expr)
    private Object parsePrimary() {
        Token token = peek();
        if (token.type == TokenType.NUMBER) {
            advance();
            try {
                return Double.parseDouble(token.text);
            } catch (NumberFormatException e) {
                throw new EvaluationException("Số không hợp lệ: " + token.text);
            }
        }
        if (token.type == TokenType.STRING) {
            advance();
            return token.text;
        }
        if (token.type == TokenType.LPAREN) {
            advance();
            Object val = parseOr();
            if (peek().type != TokenType.RPAREN) {
                throw new EvaluationException("Thiếu dấu đóng ngoặc ')' tại vị trí " + peek().pos);
            }
            advance();
            return val;
        }
        if (token.type == TokenType.IDENTIFIER) {
            advance();
            String name = token.text;
            if (peek().type == TokenType.LPAREN) {
                return parseFunctionCall(name);
            }
            // Variable lookup
            String varKey = name.toUpperCase(Locale.ROOT);
            if (variables.containsKey(varKey)) {
                Object val = variables.get(varKey);
                return val == null ? 0.0 : val;
            }
            // Unknown variable returns 0.0 by default or handles validation
            return 0.0;
        }

        throw new EvaluationException("Cú pháp không mong đợi gần '" + token.text + "' tại vị trí " + token.pos);
    }

    private Object parseFunctionCall(String name) {
        int callPos = peek().pos;
        advance(); // consume '('
        List<Object> args = new ArrayList<>();
        if (peek().type != TokenType.RPAREN) {
            args.add(parseOr());
            while (peek().type == TokenType.COMMA) {
                advance(); // consume ','
                args.add(parseOr());
            }
        }
        if (peek().type != TokenType.RPAREN) {
            throw new EvaluationException("Thiếu dấu đóng ngoặc ')' cho hàm " + name + " tại vị trí " + peek().pos);
        }
        advance(); // consume ')'

        String upper = name.toUpperCase(Locale.ROOT);
        switch (upper) {
            case "IF":
                if (args.size() < 3) throw new EvaluationException("Hàm IF cần 3 tham số: IF(điều_kiện, giá_trị_nếu_đúng, giá_trị_nếu_sai)");
                return toBool(args.get(0)) ? args.get(1) : args.get(2);
            case "MIN":
                if (args.isEmpty()) throw new EvaluationException("Hàm MIN cần ít nhất 1 tham số");
                double min = Double.MAX_VALUE;
                for (Object a : args) min = Math.min(min, toDouble(a));
                return min;
            case "MAX":
                if (args.isEmpty()) throw new EvaluationException("Hàm MAX cần ít nhất 1 tham số");
                double max = -Double.MAX_VALUE;
                for (Object a : args) max = Math.max(max, toDouble(a));
                return max;
            case "ROUND":
                if (args.isEmpty()) throw new EvaluationException("Hàm ROUND cần ít nhất 1 tham số: ROUND(số, [chữ_số_thập_phân])");
                double val = toDouble(args.get(0));
                int decimals = args.size() > 1 ? (int) Math.round(toDouble(args.get(1))) : 2;
                double factor = Math.pow(10, decimals);
                return Math.round(val * factor) / factor;
            case "ABS":
                if (args.isEmpty()) throw new EvaluationException("Hàm ABS cần 1 tham số");
                return Math.abs(toDouble(args.get(0)));
            case "CEIL":
            case "CEILING":
                if (args.isEmpty()) throw new EvaluationException("Hàm CEIL cần 1 tham số");
                return Math.ceil(toDouble(args.get(0)));
            case "FLOOR":
                if (args.isEmpty()) throw new EvaluationException("Hàm FLOOR cần 1 tham số");
                return Math.floor(toDouble(args.get(0)));
            default:
                if (functionResolver != null) {
                    Object res = functionResolver.resolve(name, args);
                    if (res != null) return res;
                }
                throw new EvaluationException("Hàm không được hỗ trợ: " + name + " tại vị trí " + callPos);
        }
    }

    public static boolean toBool(Object obj) {
        if (obj == null) return false;
        if (obj instanceof Boolean) return (Boolean) obj;
        if (obj instanceof Number) return ((Number) obj).doubleValue() != 0.0;
        String s = String.valueOf(obj).trim().toLowerCase(Locale.ROOT);
        return "true".equals(s) || "1".equals(s) || "yes".equals(s) || "pass".equals(s) || "p".equals(s);
    }

    public static double toDouble(Object obj) {
        if (obj == null) return 0.0;
        if (obj instanceof Number) return ((Number) obj).doubleValue();
        if (obj instanceof Boolean) return ((Boolean) obj) ? 1.0 : 0.0;
        try {
            return Double.parseDouble(String.valueOf(obj).trim());
        } catch (Exception e) {
            return 0.0;
        }
    }

    private static boolean compareEquals(Object a, Object b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a instanceof Number && b instanceof Number) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue()) == 0;
        }
        if (a instanceof Boolean || b instanceof Boolean) {
            return toBool(a) == toBool(b);
        }
        return String.valueOf(a).equalsIgnoreCase(String.valueOf(b));
    }
}
