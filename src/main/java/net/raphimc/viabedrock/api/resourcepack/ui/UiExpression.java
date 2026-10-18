/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonNull;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Bounded JSON UI binding expressions. No host code or external resources are evaluated. */
public final class UiExpression {

    private static final int MAX_STRING_BYTES = 1 << 20;
    private static final Pattern INTEGER_PREFIX = Pattern.compile("^[\\t\\n\\r ]*[+-]?[0-9]+");
    private static final Pattern FLOAT_VALUE = Pattern.compile("[+-]?(?:[0-9]+\\.[0-9]*|[0-9]*\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    /** A printf string conversion: optional zero flag, minimum width and byte precision. */
    private static final Pattern STRING_FORMAT = Pattern.compile("%(0?)([0-9]{1,5})?(?:\\.([0-9]{1,5}))?s");

    private final String input;
    private final Function<String, JsonElement> values;
    private int offset;
    private int depth;

    private UiExpression(final String input, final Function<String, JsonElement> values) {
        if (input.length() > 8192) {
            throw new IllegalArgumentException("UI expression is too long");
        }
        this.input = groupInput(input);
        this.values = values;
    }

    public static JsonElement evaluate(final String input, final Map<String, JsonElement> values) {
        return evaluate(input, key -> values.getOrDefault(key, JsonNull.INSTANCE));
    }

    public static JsonElement evaluate(final String input, final Function<String, JsonElement> values) {
        final UiExpression parser = new UiExpression(input, values);
        JsonElement result = parser.expression(0);
        parser.space();
        // Extra root closers can precede more authored operations; continue from the completed value.
        while (parser.take(')')) {
            result = parser.operations(result, 0);
            parser.space();
        }
        if (parser.offset != parser.input.length()) {
            throw new IllegalArgumentException("Unexpected UI expression token");
        }
        return result;
    }

    /** Retain the native scanner's completed groups before applying operator precedence. */
    private static String groupInput(final String input) {
        final ArrayList<StringBuilder> groups = new ArrayList<>();
        groups.add(new StringBuilder());
        int start = 0;
        int offset = 0;
        while (offset < input.length()) {
            final char first = input.charAt(start);
            if (start == offset) {
                if (Character.isWhitespace(first)) {
                    groups.getLast().append(first);
                    start = ++offset;
                } else if (first == '(') {
                    if (groups.size() >= 64) {
                        throw new IllegalArgumentException("UI expression is too deep");
                    }
                    groups.add(new StringBuilder());
                    start = ++offset;
                } else {
                    offset++;
                }
                continue;
            }

            if (first == '\'' || first == '"') {
                while (offset < input.length() && input.charAt(offset) != first) {
                    if (input.charAt(offset) == '\\') {
                        offset++;
                    }
                    offset++;
                }
                if (offset >= input.length()) {
                    throw new IllegalArgumentException("Unclosed UI string");
                }
                groups.getLast().append(input, start, ++offset);
            } else if ("=<>+-*/".indexOf(first) >= 0 || Character.isWhitespace(input.charAt(offset))
                    || "()$=<>+-*/".indexOf(input.charAt(offset)) >= 0) {
                // A ')' at token start is a pending token, not an immediate group close. It is discarded;
                // only a ')' at the next token boundary closes a group. Adjacent closers can therefore
                // group an expression differently from conventional parenthesis parsing.
                if (first != ')') {
                    groups.getLast().append(input, start, offset);
                }
            } else {
                offset++;
                continue;
            }

            if (offset < input.length() && input.charAt(offset) == ')') {
                if (groups.size() > 1) {
                    final StringBuilder completed = groups.removeLast();
                    groups.getLast().append('(').append(completed).append(')');
                } else {
                    groups.getLast().append(')');
                }
                offset++;
            }
            start = offset;
        }
        if (start < input.length() && input.charAt(start) != ')') {
            groups.getLast().append(input, start, input.length());
        }
        // The parser publishes the current group at end of input, including an unfinished inner group.
        return groups.getLast().toString();
    }

    public static boolean truth(final JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return false;
        }
        if (!value.isJsonPrimitive()) {
            return value.isJsonArray() && !value.getAsJsonArray().isEmpty();
        }
        final JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        if (primitive.isNumber()) {
            return primitive.getAsDouble() != 0;
        }
        return !primitive.getAsString().isEmpty();
    }

    public static String text(final JsonElement value) {
        return value == null || value.isJsonNull() ? "" : value.isJsonPrimitive() ? value.getAsString() : value.toString();
    }

    private JsonElement expression(final int minimum) {
        if (++this.depth > 64) {
            throw new IllegalArgumentException("UI expression is too deep");
        }
        try {
            return this.operations(this.atom(), minimum);
        } finally {
            this.depth--;
        }
    }

    private JsonElement operations(JsonElement left, final int minimum) {
        while (true) {
            this.space();
            final int start = this.offset;
            final String operator = this.operator();
            final int precedence = precedence(operator);
            if (precedence < minimum) {
                this.offset = start;
                return left;
            }
            left = apply(operator, left, this.expression(precedence + 1));
        }
    }

    private JsonElement atom() {
        this.space();
        if (this.word("not")) {
            return new JsonPrimitive(!truth(this.expression(6)));
        }
        if (this.take('(')) {
            final JsonElement value = this.expression(0);
            this.space();
            if (!this.take(')')) {
                throw new IllegalArgumentException("Unclosed UI expression");
            }
            return value;
        }
        if (this.take('-')) {
            return number(-numeric(this.atom()));
        }
        if (this.offset < this.input.length() && (this.input.charAt(this.offset) == '\'' || this.input.charAt(this.offset) == '"')) {
            final char quote = this.input.charAt(this.offset++);
            final StringBuilder value = new StringBuilder();
            while (this.offset < this.input.length()) {
                final char character = this.input.charAt(this.offset++);
                if (character == quote) {
                    return new JsonPrimitive(value.toString());
                }
                if (character == '\\' && this.offset < this.input.length()) {
                    value.append(this.input.charAt(this.offset++));
                } else {
                    value.append(character);
                }
            }
            throw new IllegalArgumentException("Unclosed UI string");
        }
        final int start = this.offset;
        while (this.offset < this.input.length()) {
            final char character = this.input.charAt(this.offset);
            if (Character.isWhitespace(character) || "()=<>+-*/'".indexOf(character) >= 0) {
                break;
            }
            this.offset++;
        }
        if (start == this.offset) {
            throw new IllegalArgumentException("Missing UI expression value");
        }
        final String token = this.input.substring(start, this.offset);
        if ("true".equals(token) || "false".equals(token)) {
            return new JsonPrimitive(Boolean.parseBoolean(token));
        }
        if (token.charAt(0) == '#' || token.charAt(0) == '$') {
            final JsonElement value = this.values.apply(token);
            return value == null ? JsonNull.INSTANCE : value;
        }
        return generated(token);
    }

    private String operator() {
        if (this.word("or")) {
            return "or";
        }
        if (this.word("and")) {
            return "and";
        }
        if (this.offset < this.input.length() && "=<>+-*/".indexOf(this.input.charAt(this.offset)) >= 0) {
            final char operator = this.input.charAt(this.offset++);
            if ((operator == '<' || operator == '>') && this.take('=')) {
                return operator + "=";
            }
            return Character.toString(operator);
        }
        return "";
    }

    private static int precedence(final String operator) {
        return switch (operator) {
            case "or", "and" -> 1;
            case "=", "<", ">", "<=", ">=" -> 2;
            case "+", "-" -> 3;
            case "*", "/" -> 4;
            default -> -1;
        };
    }

    private static JsonElement apply(final String operator, final JsonElement left, final JsonElement right) {
        final boolean strings = isString(left) || isString(right);
        return switch (operator) {
            case "or" -> new JsonPrimitive(truth(left) || truth(right));
            case "and" -> new JsonPrimitive(truth(left) && truth(right));
            case "=" -> new JsonPrimitive(left == null || left.isJsonNull() || right == null || right.isJsonNull()
                    ? strings ? text(left).equals(text(right)) : numeric(left) == numeric(right)
                    : strings ? isString(left) && isString(right) ? text(left).equals(text(right))
                    : (isString(left) ? text(left).isEmpty() && numeric(right) == 0 : text(right).isEmpty() && numeric(left) == 0)
                    : numericEquals(left, right));
            case "+" -> strings ? generated(text(left) + text(right)) : arithmetic(numeric(left) + numeric(right), left, right);
            case "-" -> strings ? generated(isString(left) && isString(right) ? text(left).replace(text(right), "") : text(left)) : arithmetic(numeric(left) - numeric(right), left, right);
            case "*" -> isString(left) && STRING_FORMAT.matcher(text(left)).matches()
                    ? format(text(left), text(right))
                    : isString(left) ? new JsonPrimitive("") : isString(right) ? left : arithmetic(numeric(left) * numeric(right), left, right);
            case "/" -> {
                if (isString(left) && isString(right) && !text(right).isEmpty()) {
                    // Native 1.26.60 counts the divisor's non-overlapping occurrences, e.g. 'aaaa' / 'aa' = 2.
                    yield new JsonPrimitive(occurrences(text(left), text(right)));
                }
                if (isString(left) || isString(right)) {
                    throw new IllegalArgumentException("Unsupported UI string division");
                }
                yield arithmetic(numeric(left) / numeric(right), left, right);
            }
            case "<" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) < 0 : numeric(left) < numeric(right));
            case ">" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) > 0 : numeric(left) > numeric(right));
            case "<=" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) <= 0 : numeric(left) <= numeric(right));
            case ">=" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) >= 0 : numeric(left) >= numeric(right));
            default -> throw new IllegalArgumentException("Unsupported UI operator");
        };
    }

    private static int stringOrder(final JsonElement left, final JsonElement right) {
        return Arrays.compareUnsigned(text(left).getBytes(StandardCharsets.UTF_8), text(right).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Formats one string like printf: the precision keeps at most that many UTF-8 bytes, then the width pads on the
     * left to that many bytes. A value at least as wide stays unchanged, which packs test with
     * {@code ('%0700s' * #text) = #text}.
     */
    private static JsonElement format(final String format, final String value) {
        final var matcher = STRING_FORMAT.matcher(format);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Unsupported UI string format");
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (matcher.group(3) != null) {
            bytes = Arrays.copyOf(bytes, Math.min(Integer.parseInt(matcher.group(3)), bytes.length));
        }
        final String text = new String(bytes, StandardCharsets.UTF_8);
        final int width = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
        final int padding = width - bytes.length;
        return generated(padding > 0 ? (matcher.group(1).isEmpty() ? " " : "0").repeat(padding) + text : text);
    }

    /** Native string operators feed their output back into the unquoted-value parser. */
    private static JsonElement generated(final String value) {
        if (value.length() > MAX_STRING_BYTES || value.getBytes(StandardCharsets.UTF_8).length > MAX_STRING_BYTES) {
            throw new IllegalArgumentException("UI expression string exceeds limits");
        }
        final var integer = INTEGER_PREFIX.matcher(value);
        if (integer.find()) {
            try {
                return new JsonPrimitive(Integer.parseInt(integer.group().trim()));
            } catch (final NumberFormatException invalid) {
                throw new IllegalArgumentException("UI integer exceeds native bounds", invalid);
            }
        }
        if (FLOAT_VALUE.matcher(value).matches()) {
            final float parsed = Float.parseFloat(value);
            if (Float.isFinite(parsed)) {
                return new JsonPrimitive(parsed);
            }
        }
        if (value.equals("true") || value.equals("false")) {
            return new JsonPrimitive(Boolean.parseBoolean(value));
        }
        return new JsonPrimitive(value);
    }

    private static boolean isString(final JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static boolean numericEquals(final JsonElement left, final JsonElement right) {
        if (left.isJsonPrimitive() && right.isJsonPrimitive()) {
            if (left.getAsJsonPrimitive().isBoolean() || right.getAsJsonPrimitive().isBoolean()) {
                return truth(left) == truth(right);
            }
            // Native equality reads both numeric operands as floats, including integer binding values.
            return (float) numeric(left) == (float) numeric(right);
        }
        return numeric(left) == numeric(right);
    }

    private static double numeric(final JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return 0;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean() ? 1 : 0;
        }
        try {
            return Double.parseDouble(text(value));
        } catch (final NumberFormatException invalid) {
            return 0;
        }
    }

    private static JsonElement arithmetic(final double value, final JsonElement left, final JsonElement right) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite UI expression result");
        }
        final boolean integral = integralOperand(left) && integralOperand(right);
        if (integral) {
            if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("UI integer exceeds native bounds");
            }
            return new JsonPrimitive((int) value);
        }
        return new JsonPrimitive((float) value);
    }

    private static boolean integralOperand(final JsonElement value) {
        return value.isJsonPrimitive() && (value.getAsJsonPrimitive().isBoolean()
                || value.getAsJsonPrimitive().isNumber() && value.toString().matches("-?[0-9]+"));
    }

    private static JsonElement number(final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite UI expression result");
        }
        return new JsonPrimitive(value);
    }

    private void space() {
        while (this.offset < this.input.length() && Character.isWhitespace(this.input.charAt(this.offset))) {
            this.offset++;
        }
    }

    private boolean take(final char character) {
        if (this.offset < this.input.length() && this.input.charAt(this.offset) == character) {
            this.offset++;
            return true;
        }
        return false;
    }

    private boolean word(final String word) {
        if (this.input.startsWith(word, this.offset) && (this.offset + word.length() == this.input.length()
                || !Character.isLetterOrDigit(this.input.charAt(this.offset + word.length()))
                && this.input.charAt(this.offset + word.length()) != '_')) {
            this.offset += word.length();
            return true;
        }
        return false;
    }

    private static int occurrences(final String text, final String part) {
        int count = 0;
        for (int index = text.indexOf(part); index >= 0; index = text.indexOf(part, index + part.length())) {
            count++;
        }
        return count;
    }

}
