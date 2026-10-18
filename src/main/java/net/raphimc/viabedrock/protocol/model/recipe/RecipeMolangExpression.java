/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model.recipe;

import net.raphimc.viabedrock.api.util.Fnv1;
import net.raphimc.viabedrock.api.util.MoLangEngine;
import net.raphimc.viabedrock.api.util.MoLangMath;
import net.raphimc.viabedrock.api.util.MoLangParser;
import org.redlance.mocha.parser.ast.*;
import org.redlance.mocha.runtime.MolangInterpreter;
import org.redlance.mocha.runtime.Scope;
import org.redlance.mocha.runtime.value.Function;
import org.redlance.mocha.runtime.value.MutableObjectBinding;
import org.redlance.mocha.runtime.value.ObjectValue;
import org.redlance.mocha.runtime.value.Value;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Native recipe expressions use the tags query group, independently of Actor query bindings. */
public final class RecipeMolangExpression {

    private static final Set<String> TAG_QUERIES = Set.of("any_tag", "all_tags");
    private static final Set<String> VARIABLE_NAMESPACES = Set.of("v", "variable", "t", "temp", "c", "context");
    private static final Set<String> CONTROL_FUNCTIONS = Set.of("loop", "for_each");
    // This frame has no Actor/context variable provider. Missing properties
    // cannot become writable storage through an assignment.
    private static final ObjectValue ABSENT_VARIABLES = name -> null;
    private final List<Expression> expressions;

    private RecipeMolangExpression(final List<Expression> expressions) {
        this.expressions = List.copyOf(expressions);
    }

    public static Optional<RecipeMolangExpression> compile(final String source) {
        if (source == null || source.isBlank()) {
            return Optional.empty();
        }
        try {
            final MoLangParser.Syntax syntax = MoLangParser.parseSyntax(source);
            final Scope scope = MolangInterpreter.standard().scope();
            final ObjectValue math = MoLangMath.extend((ObjectValue) scope.get("math"));
            return Optional.of(new RecipeMolangExpression(MoLangEngine.compile(compile(syntax.expressions(), math, syntax))));
        } catch (final IOException exception) {
            return Optional.empty();
        }
    }

    private static List<Expression> compile(final List<Expression> expressions, final ObjectValue math, final MoLangParser.Syntax syntax) throws IOException {
        final List<Expression> result = new ArrayList<>(expressions.size());
        for (final Expression expression : expressions) {
            result.add(compile(expression, false, math, syntax));
        }
        return List.copyOf(result);
    }

    /** Validate every branch, and lower bare tag queries to their implicit zero-argument invocation. */
    private static Expression compile(final Expression expression, final boolean callable, final ObjectValue math, final MoLangParser.Syntax syntax) throws IOException {
        if (expression instanceof CallExpression call) {
            if (call.function() instanceof AccessExpression access && access.object() instanceof IdentifierExpression identifier) {
                if (isQuery(identifier.name()) && call.arguments().isEmpty()) {
                    throw new IOException("A tag query requires an argument list with at least one value");
                }
                if (identifier.name().equalsIgnoreCase("math")) {
                    if (mathArguments(access.property().toLowerCase(Locale.ROOT)) != call.arguments().size()) {
                        throw new IOException("Incorrect math argument count");
                    }
                    for (final Expression argument : call.arguments()) {
                        numericOperand(argument);
                    }
                } else if (isQuery(identifier.name())) {
                    for (final Expression argument : call.arguments()) {
                        tagOperand(argument);
                    }
                }
            }
            for (final Expression argument : call.arguments()) {
                argumentSyntax(argument, call.arguments().size() == 1, syntax);
            }
            return new CallExpression(compile(call.function(), true, math, syntax), compile(call.arguments(), math, syntax));
        } else if (expression instanceof AccessExpression access) {
            if (access.object() instanceof IdentifierExpression identifier) {
                final String root = identifier.name().toLowerCase(Locale.ROOT);
                final String property = access.property().toLowerCase(Locale.ROOT);
                if (isQuery(root)) {
                    if (!TAG_QUERIES.contains(property)) {
                        throw new IOException("Query outside the native tags context");
                    }
                    return callable ? access : new CallExpression(access, List.of());
                } else if (root.equals("math")) {
                    if (math.getProperty(property) == null || (callable
                            ? mathArguments(property) < 0 || !(math.get(property) instanceof Function) : !property.equals("pi"))) {
                        throw new IOException("Unknown math member");
                    }
                } else if (!VARIABLE_NAMESPACES.contains(root) || callable) {
                    throw new IOException("Unknown expression namespace or function");
                }
                return access;
            }
            if (callable) {
                throw new IOException("A value cannot be called as a function");
            }
            return new AccessExpression(compile(access.object(), false, math, syntax), access.property());
        } else if (expression instanceof IdentifierExpression identifier) {
            if (!(callable && CONTROL_FUNCTIONS.contains(identifier.name().toLowerCase(Locale.ROOT)))
                    && !identifier.name().equalsIgnoreCase("this")) {
                throw new IOException("Unknown expression identifier");
            }
        } else if (expression instanceof BinaryExpression binary) {
            if (binary.op() == BinaryExpression.Op.ASSIGN && !writable(binary.left())) {
                throw new IOException("The expression target is read-only");
            }
            switch (binary.op()) {
                case ADD, SUB, MUL, DIV, AND, OR -> {
                    numericOperand(binary.left());
                    numericOperand(binary.right());
                }
                default -> { }
            }
            return new BinaryExpression(binary.op(), compile(binary.left(), false, math, syntax), compile(binary.right(), false, math, syntax));
        } else if (expression instanceof UnaryExpression unary) {
            if (unary.op() == UnaryExpression.Op.RETURN) {
                if (containsReturn(unary.expression())) {
                    throw new IOException("A returned scope cannot itself return");
                }
            } else {
                numericOperand(unary.expression());
            }
            return new UnaryExpression(unary.op(), compile(unary.expression(), false, math, syntax));
        } else if (expression instanceof TernaryConditionalExpression ternary) {
            return new TernaryConditionalExpression(compile(ternary.condition(), false, math, syntax),
                    compile(ternary.trueExpression(), false, math, syntax), compile(ternary.falseExpression(), false, math, syntax));
        } else if (expression instanceof ExecutionScopeExpression block) {
            return new ExecutionScopeExpression(compile(block.expressions(), math, syntax));
        } else if (expression instanceof ArrayAccessExpression array) {
            return new ArrayAccessExpression(compile(array.array(), false, math, syntax), compile(array.index(), false, math, syntax));
        } else if (!(expression instanceof FloatExpression || expression instanceof StringExpression || expression instanceof StatementExpression)) {
            throw new IOException("Unknown expression node");
        }
        return expression;
    }

    private static boolean containsReturn(final Expression expression) {
        return switch (expression) {
            case UnaryExpression unary -> unary.op() == UnaryExpression.Op.RETURN || containsReturn(unary.expression());
            case BinaryExpression binary -> containsReturn(binary.left()) || containsReturn(binary.right());
            case TernaryConditionalExpression conditional -> containsReturn(conditional.condition())
                    || containsReturn(conditional.trueExpression()) || containsReturn(conditional.falseExpression());
            case ExecutionScopeExpression block -> block.expressions().stream().anyMatch(RecipeMolangExpression::containsReturn);
            case CallExpression call -> containsReturn(call.function()) || call.arguments().stream().anyMatch(RecipeMolangExpression::containsReturn);
            case ArrayAccessExpression array -> containsReturn(array.array()) || containsReturn(array.index());
            case AccessExpression access -> containsReturn(access.object());
            default -> false;
        };
    }

    private static void numericOperand(final Expression expression) throws IOException {
        if (expression instanceof BinaryExpression binary && binary.op() == BinaryExpression.Op.ASSIGN) {
            throw new IOException("An assignment is not a numeric operand");
        }
    }

    private static void tagOperand(final Expression expression) throws IOException {
        if (expression instanceof ExecutionScopeExpression) {
            throw new IOException("A tag argument cannot be a scope");
        } else if (expression instanceof TernaryConditionalExpression conditional) {
            tagOperand(conditional.trueExpression());
            tagOperand(conditional.falseExpression());
        } else if (expression instanceof BinaryExpression binary && binary.op() == BinaryExpression.Op.CONDITIONAL) {
            tagOperand(binary.right());
        }
    }

    /** Commas and conditional branches require explicitly grouped assignment values. */
    private static void argumentSyntax(final Expression expression, final boolean assignmentAllowed, final MoLangParser.Syntax syntax) throws IOException {
        if (syntax.isParenthesized(expression) || expression instanceof ExecutionScopeExpression || expression instanceof CallExpression) {
            return;
        }
        if (expression instanceof BinaryExpression binary) {
            if (binary.op() == BinaryExpression.Op.ASSIGN && !assignmentAllowed) {
                throw new IOException("An assignment argument requires parentheses");
            }
            argumentSyntax(binary.left(), false, syntax);
            argumentSyntax(binary.right(), false, syntax);
        } else if (expression instanceof TernaryConditionalExpression conditional) {
            argumentSyntax(conditional.condition(), false, syntax);
            argumentSyntax(conditional.trueExpression(), false, syntax);
            argumentSyntax(conditional.falseExpression(), false, syntax);
        } else if (expression instanceof UnaryExpression unary) {
            argumentSyntax(unary.expression(), false, syntax);
        }
    }

    private static boolean writable(final Expression expression) {
        if (expression instanceof AccessExpression access) {
            if (access.object() instanceof IdentifierExpression identifier) {
                return Set.of("v", "variable", "t", "temp").contains(identifier.name().toLowerCase(Locale.ROOT));
            }
            return writable(access.object());
        } else if (expression instanceof ArrayAccessExpression array) {
            return writable(array.array());
        }
        return false;
    }

    /** Target 1.26.51.1 compiler signatures, independent of extra functions exposed by the shared engine. */
    private static int mathArguments(final String name) {
        return switch (name) {
            case "abs", "acos", "asin", "atan", "ceil", "cos", "exp", "floor", "hermite_blend", "ln", "min_angle",
                    "round", "sign", "sin", "sqrt", "trunc" -> 1;
            case "atan2", "copy_sign", "max", "min", "mod", "pow", "random", "random_integer" -> 2;
            case "clamp", "die_roll", "die_roll_integer", "ease_in_back", "ease_in_bounce", "ease_in_circ", "ease_in_cubic",
                    "ease_in_elastic", "ease_in_expo", "ease_in_out_back", "ease_in_out_bounce", "ease_in_out_circ", "ease_in_out_cubic",
                    "ease_in_out_elastic", "ease_in_out_expo", "ease_in_out_quad", "ease_in_out_quart", "ease_in_out_quint", "ease_in_out_sine",
                    "ease_in_quad", "ease_in_quart", "ease_in_quint", "ease_in_sine", "ease_out_back", "ease_out_bounce", "ease_out_circ",
                    "ease_out_cubic", "ease_out_elastic", "ease_out_expo", "ease_out_quad", "ease_out_quart", "ease_out_quint", "ease_out_sine",
                    "inverse_lerp", "lerp", "lerprotate" -> 3;
            default -> -1;
        };
    }

    private static boolean isQuery(final String name) {
        return name.equalsIgnoreCase("q") || name.equalsIgnoreCase("query");
    }

    public boolean matches(final Collection<String> tags) {
        final Scope scope = MolangInterpreter.standard().scope();
        final MutableObjectBinding queries = new MutableObjectBinding();
        final Set<Long> hashes = new HashSet<>();
        tags.forEach(tag -> hashes.add(tagHash(tag)));
        queries.set("any_tag", tagQuery(hashes, false));
        queries.set("all_tags", tagQuery(hashes, true));
        scope.set("q", queries);
        scope.set("query", queries);
        scope.set("v", ABSENT_VARIABLES);
        scope.set("variable", ABSENT_VARIABLES);
        scope.set("c", ABSENT_VARIABLES);
        scope.set("context", ABSENT_VARIABLES);
        final Value value = MoLangEngine.eval(scope, this.expressions);
        // The native predicate reads the result union as a float, including
        // the low word of a string's HashedString value.
        return value.isString() ? Float.intBitsToFloat((int) tagHash(value.getAsString())) != 0 : value.getAsNumber() != 0;
    }

    private static long tagHash(final String value) {
        final int terminator = value.indexOf('\0');
        final String text = terminator < 0 ? value : value.substring(0, terminator);
        return text.isEmpty() ? 0 : Fnv1.fnv1_64(text.getBytes(StandardCharsets.UTF_8));
    }

    private static Function<Object> tagQuery(final Set<Long> tags, final boolean all) {
        return (context, arguments) -> {
            if (arguments.length() == 0) {
                return Value.of(false);
            }
            for (int index = 0; index < arguments.length(); index++) {
                final Value value = arguments.next().eval();
                final long hash = value.isString() ? tagHash(value.getAsString())
                        : Integer.toUnsignedLong(Float.floatToRawIntBits(value.getAsNumber()));
                final boolean found = tags.contains(hash);
                if (found != all) {
                    return Value.of(found);
                }
            }
            return Value.of(all);
        };
    }

}
