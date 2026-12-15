package com.feng.fengmcpgateway.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * 数学表达式求值：自写递归下降解析（表达式 -> 项 -> 因子），支持 + - * / % ^ 和括号。
 * 不引第三方库、不用脚本引擎，无注入面。
 */
public class CalculatorTool {

    @Tool(description = "Evaluate a math expression supporting + - * / % ^ parentheses and decimals, e.g. (1+2)*3^2")
    public String calculator(
            @ToolParam(description = "math expression, e.g. (1+2)*3^2") String expression) {
        Parser p = new Parser(expression);
        double v = p.parseExpression();
        p.expectEnd();
        if (v == Math.rint(v) && !Double.isInfinite(v) && Math.abs(v) < 1e15) {
            return String.valueOf((long) v);
        }
        return String.valueOf(v);
    }

    static final class Parser {
        private final String src;
        private int pos;

        Parser(String src) {
            this.src = src == null ? "" : src;
        }

        double parseExpression() {
            double v = parseTerm();
            while (true) {
                skipSpaces();
                if (consume('+')) {
                    v += parseTerm();
                } else if (consume('-')) {
                    v -= parseTerm();
                } else {
                    return v;
                }
            }
        }

        private double parseTerm() {
            double v = parseFactor();
            while (true) {
                skipSpaces();
                if (consume('*')) {
                    v *= parseFactor();
                } else if (consume('/')) {
                    double d = parseFactor();
                    if (d == 0) {
                        throw new IllegalArgumentException("除数为 0");
                    }
                    v /= d;
                } else if (consume('%')) {
                    double d = parseFactor();
                    if (d == 0) {
                        throw new IllegalArgumentException("取模除数为 0");
                    }
                    v %= d;
                } else {
                    return v;
                }
            }
        }

        private double parseFactor() {
            skipSpaces();
            if (consume('+')) {
                return parseFactor();
            }
            if (consume('-')) {
                return -parseFactor();
            }
            double base;
            if (consume('(')) {
                base = parseExpression();
                skipSpaces();
                if (!consume(')')) {
                    throw new IllegalArgumentException("缺少右括号，位置 " + pos);
                }
            } else {
                base = parseNumber();
            }
            skipSpaces();
            if (consume('^')) {
                return Math.pow(base, parseFactor()); // 右结合
            }
            return base;
        }

        private double parseNumber() {
            skipSpaces();
            int start = pos;
            while (pos < src.length() && (Character.isDigit(src.charAt(pos)) || src.charAt(pos) == '.')) {
                pos++;
            }
            if (start == pos) {
                throw new IllegalArgumentException("位置 " + pos + " 处应为数字，收到: "
                        + (pos < src.length() ? src.charAt(pos) : "表达式结尾"));
            }
            try {
                return Double.parseDouble(src.substring(start, pos));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("非法数字: " + src.substring(start, pos));
            }
        }

        void expectEnd() {
            skipSpaces();
            if (pos < src.length()) {
                throw new IllegalArgumentException("位置 " + pos + " 处有多余内容: " + src.substring(pos));
            }
        }

        private boolean consume(char c) {
            if (pos < src.length() && src.charAt(pos) == c) {
                pos++;
                return true;
            }
            return false;
        }

        private void skipSpaces() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }
    }
}