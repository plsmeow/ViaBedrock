/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.util;

import org.redlance.mocha.parser.ast.AccessExpression;
import org.redlance.mocha.parser.ast.ArrayAccessExpression;
import org.redlance.mocha.parser.ast.BinaryExpression;
import org.redlance.mocha.parser.ast.CallExpression;
import org.redlance.mocha.parser.ast.ExecutionScopeExpression;
import org.redlance.mocha.parser.ast.Expression;
import org.redlance.mocha.parser.ast.FloatExpression;
import org.redlance.mocha.parser.ast.IdentifierExpression;
import org.redlance.mocha.parser.ast.StatementExpression;
import org.redlance.mocha.parser.ast.StringExpression;
import org.redlance.mocha.parser.ast.TernaryConditionalExpression;
import org.redlance.mocha.parser.ast.UnaryExpression;
import org.redlance.mocha.runtime.ExecutionContext;
import org.redlance.mocha.runtime.ExpressionInterpreter;
import org.redlance.mocha.runtime.MolangInterpreter;
import org.redlance.mocha.runtime.Scope;
import org.redlance.mocha.runtime.value.ArrayValue;
import org.redlance.mocha.runtime.value.Function;
import org.redlance.mocha.runtime.value.MutableObjectBinding;
import org.redlance.mocha.runtime.value.NumberValue;
import org.redlance.mocha.runtime.value.ObjectProperty;
import org.redlance.mocha.runtime.value.ObjectValue;
import org.redlance.mocha.runtime.value.Value;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Compiles native Molang result slots and control flow into bounded host evaluation. */
final class MoLangControlFlow {

    private static final String READ = "\0viabedrock_read";
    private static final String COALESCE = "\0viabedrock_coalesce";
    static final String EQUAL = "\0viabedrock_equal";
    static final String LOOP = "\0viabedrock_loop";
    static final String FOR_EACH = "\0viabedrock_for_each";
    static final String CONTINUE = "\0viabedrock_continue";
    private static final String RETURN = "\0viabedrock_return";
    private static final String BREAK = "\0viabedrock_break";
    private static final String LOAD = "\0viabedrock_load";
    private static final String STORE = "\0viabedrock_store";
    private static final String EXECUTE_SCOPE = "\0viabedrock_scope";
    private static final Set<String> RANDOM_MATH = Set.of("random", "random_integer", "die_roll", "die_roll_integer");
    private static final ObjectValue CONSTANT_MATH = MoLangMath.extend((ObjectValue) MolangInterpreter.standard().scope().get("math"));
    private static final int LOOP_LIMIT = 16384;
    private int remaining = LOOP_LIMIT;

    MoLangControlFlow() {
    }

    static List<Expression> lower(final List<Expression> expressions) throws IOException {
        if (expressions.size() == 1 && constantNumber(expressions.getFirst(), 0)) {
            return List.of(quiet(expressions.getFirst()));
        }
        return lower(expressions, 0);
    }

    private static List<Expression> lower(final List<Expression> expressions, final int depth) throws IOException {
        final List<Expression> result = new ArrayList<>(expressions.size());
        for (final Expression expression : expressions) {
            result.add(lower(expression, depth));
        }
        return List.copyOf(result);
    }

    private static Expression lower(final Expression expression, final int depth) throws IOException {
        if (depth > 64) {
            throw new IOException("The Molang expression is too deeply nested");
        }
        if (constantNumber(expression, depth)) {
            return load(quiet(expression));
        }
        if (expression instanceof UnaryExpression unary) {
            final Expression value = lower(unary.expression(), depth + 1);
            return unary.op() == UnaryExpression.Op.RETURN ? call(RETURN, List.of(value)) : load(new UnaryExpression(unary.op(), value));
        } else if (expression instanceof StatementExpression statement) {
            return call(statement.op() == StatementExpression.Op.BREAK ? BREAK : CONTINUE, List.of());
        } else if (expression instanceof CallExpression function) {
            final List<Expression> arguments = new ArrayList<>();
            final String control = function.function() instanceof IdentifierExpression identifier ? identifier.name().toLowerCase(Locale.ROOT) : "";
            final boolean math = math(function.function());
            for (int index = 0; index < function.arguments().size(); index++) {
                final Expression argument = function.arguments().get(index);
                if (control.equals("for_each") && index == 0) {
                    arguments.add(target(argument, depth + 1));
                } else if ((control.equals("loop") && index == 1 || control.equals("for_each") && index == 2)
                        && argument instanceof ExecutionScopeExpression body) {
                    arguments.add(block(body, depth + 1));
                } else if (!math && !control.equals("loop") && !control.equals("for_each") && (constantNumber(argument, depth + 1) || argument instanceof StringExpression)) {
                    arguments.add(quiet(argument));
                } else {
                    arguments.add(lower(argument, depth + 1));
                }
            }
            if (control.equals("loop")) {
                // A counted loop leaves the result pointer selected by its count or body.
                return call(LOOP, arguments);
            } else if (control.equals("for_each")) {
                return load(call(FOR_EACH, arguments));
            }
            return load(new CallExpression(callee(function.function(), depth + 1), List.copyOf(arguments)));
        } else if (expression instanceof BinaryExpression binary) {
            if (binary.op() == BinaryExpression.Op.ASSIGN) {
                final Expression value = temporary(binary.left()) && constantNumber(binary.right(), depth + 1)
                    ? quiet(binary.right()) : lower(binary.right(), depth + 1);
                return call(STORE, List.of(target(binary.left(), depth + 1), value));
            }
            if (binary.op() == BinaryExpression.Op.NULL_COALESCE) {
                return call(COALESCE, List.of(lower(binary.left(), depth + 1), lower(binary.right(), depth + 1)));
            }
            if (binary.op() == BinaryExpression.Op.CONDITIONAL) {
                return new BinaryExpression(binary.op(), lower(binary.left(), depth + 1), lower(binary.right(), depth + 1));
            }
            final boolean inline = binary.op() != BinaryExpression.Op.AND && binary.op() != BinaryExpression.Op.OR;
            final Expression left = inline && constantNumber(binary.left(), depth + 1) ? quiet(binary.left()) : lower(binary.left(), depth + 1);
            final Expression right = inline && constantNumber(binary.right(), depth + 1) ? quiet(binary.right()) : lower(binary.right(), depth + 1);
            if (binary.op() == BinaryExpression.Op.EQ || binary.op() == BinaryExpression.Op.NEQ) {
                final Expression equality = call(EQUAL, List.of(left, right));
                return load(binary.op() == BinaryExpression.Op.EQ ? equality : new UnaryExpression(UnaryExpression.Op.LOGICAL_NEGATION, equality));
            }
            return load(new BinaryExpression(binary.op(), left, right));
        } else if (expression instanceof TernaryConditionalExpression ternary) {
            return new TernaryConditionalExpression(lower(ternary.condition(), depth + 1), lower(ternary.trueExpression(), depth + 1), lower(ternary.falseExpression(), depth + 1));
        } else if (expression instanceof ExecutionScopeExpression body) {
            return call(EXECUTE_SCOPE, List.of(block(body, depth + 1)));
        } else if (expression instanceof AccessExpression access) {
            final Expression object = lower(access.object(), depth + 1);
            return variable(access.object()) ? call(READ, List.of(object, new StringExpression(access.property())))
                : load(new AccessExpression(object, access.property()));
        } else if (expression instanceof ArrayAccessExpression array) {
            return load(new ArrayAccessExpression(lower(array.array(), depth + 1), lower(array.index(), depth + 1)));
        } else if (expression instanceof StringExpression || expression instanceof IdentifierExpression identifier && identifier.name().equalsIgnoreCase("this")) {
            return load(expression);
        }
        return expression;
    }

    private static ExecutionScopeExpression block(final ExecutionScopeExpression body, final int depth) throws IOException {
        final List<Expression> expressions = new ArrayList<>(lower(body.expressions(), depth));
        expressions.add(load(FloatExpression.ZERO));
        return new ExecutionScopeExpression(List.copyOf(expressions));
    }

    private static Expression callee(final Expression expression, final int depth) throws IOException {
        return expression instanceof AccessExpression access
            ? new AccessExpression(lower(access.object(), depth), access.property()) : expression;
    }

    private static boolean temporary(final Expression expression) {
        if (expression instanceof AccessExpression access) {
            if (access.object() instanceof IdentifierExpression identifier) {
                return identifier.name().equalsIgnoreCase("temp") || identifier.name().equalsIgnoreCase("t");
            }
            return temporary(access.object());
        }
        return false;
    }

    private static boolean math(final Expression expression) {
        return expression instanceof AccessExpression access && access.object() instanceof IdentifierExpression identifier
            && identifier.name().equalsIgnoreCase("math");
    }

    /** Numeric compiler constants can be embedded in temporary-store and operator payloads. */
    private static boolean constantNumber(final Expression expression, final int depth) {
        if (depth > 64) {
            return false;
        }
        return switch (expression) {
            case FloatExpression _ -> true;
            case AccessExpression access -> math(access) && access.property().equalsIgnoreCase("pi");
            case UnaryExpression unary -> unary.op() != UnaryExpression.Op.RETURN && constantNumber(unary.expression(), depth + 1);
            case BinaryExpression binary -> binary.op() != BinaryExpression.Op.ASSIGN && binary.op() != BinaryExpression.Op.ARROW
                && binary.op() != BinaryExpression.Op.NULL_COALESCE
                && constantNumber(binary.left(), depth + 1) && constantNumber(binary.right(), depth + 1);
            case TernaryConditionalExpression conditional -> constantNumber(conditional.condition(), depth + 1)
                && constantNumber(conditional.trueExpression(), depth + 1) && constantNumber(conditional.falseExpression(), depth + 1);
            case CallExpression function -> math(function.function())
                && function.function() instanceof AccessExpression access
                && !RANDOM_MATH.contains(access.property().toLowerCase(Locale.ROOT))
                && CONSTANT_MATH.get(access.property()) instanceof Function
                && function.arguments().stream().allMatch(argument -> constantNumber(argument, depth + 1));
            default -> false;
        };
    }

    /** Evaluate native numeric constants without changing the result pointer. */
    private static Expression quiet(final Expression expression) {
        return switch (expression) {
            case BinaryExpression binary -> {
                final Expression left = quiet(binary.left());
                final Expression right = quiet(binary.right());
                if (binary.op() == BinaryExpression.Op.EQ || binary.op() == BinaryExpression.Op.NEQ) {
                    final Expression equality = call(EQUAL, List.of(left, right));
                    yield binary.op() == BinaryExpression.Op.EQ ? equality : new UnaryExpression(UnaryExpression.Op.LOGICAL_NEGATION, equality);
                }
                yield new BinaryExpression(binary.op(), left, right);
            }
            case UnaryExpression unary -> new UnaryExpression(unary.op(), quiet(unary.expression()));
            case TernaryConditionalExpression conditional -> new TernaryConditionalExpression(quiet(conditional.condition()),
                quiet(conditional.trueExpression()), quiet(conditional.falseExpression()));
            case CallExpression function -> new CallExpression(function.function(), function.arguments().stream().map(MoLangControlFlow::quiet).toList());
            default -> expression;
        };
    }

    private static Expression load(final Expression expression) {
        return call(LOAD, List.of(expression));
    }

    private static Expression target(final Expression expression, final int depth) throws IOException {
        return expression instanceof AccessExpression access
            ? new AccessExpression(lower(access.object(), depth + 1), access.property()) : lower(expression, depth);
    }

    private static boolean variable(final Expression expression) {
        if (expression instanceof IdentifierExpression identifier) {
            return switch (identifier.name().toLowerCase(Locale.ROOT)) {
                case "variable", "v", "temp", "t", "context", "c" -> true;
                default -> false;
            };
        } else if (expression instanceof AccessExpression access) {
            return variable(access.object());
        } else if (expression instanceof ArrayAccessExpression array) {
            return variable(array.array());
        }
        return false;
    }

    private static CallExpression call(final String name, final List<Expression> arguments) {
        return new CallExpression(new IdentifierExpression(name), arguments);
    }

    /** Binds the lowered control-flow calls once for an evaluation group that owns this runtime and result slot. */
    Map<String, ObjectProperty> functions(final Result result) {
        final MoLangControlFlow runtime = this;
        final Map<String, ObjectProperty> functions = new HashMap<>();
        final BiConsumer<String, Function<Object>> bind = (name, function) -> functions.put(name, ObjectProperty.property(function, false));
        bind.accept(LOAD, (Function<Object>) (_, arguments) -> {
            final Value value = arguments.next().eval();
            result.set(value);
            return value;
        });
        bind.accept(READ, (Function<Object>) (_, arguments) -> {
            final Value object = arguments.next().eval();
            final String name = arguments.next().eval().getAsString();
            if (!(object instanceof ObjectValue binding)) {
                result.set(NumberValue.zero());
                throw FlowSignal.UNDEFINED;
            }
            final var property = binding.getProperty(name);
            if (property == null) {
                result.set(NumberValue.zero());
                throw FlowSignal.UNDEFINED;
            }
            final Value value = property.value();
            result.reference = () -> requireProperty(binding, name);
            return value;
        });
        bind.accept(STORE, (Function<Object>) (context, arguments) -> {
            final AccessExpression target = (AccessExpression) arguments.next().expression();
            final Value value = arguments.next().eval();
            if (context.eval(target.object()) instanceof ObjectValue binding) {
                binding.set(target.property(), value instanceof NumberValue && !Float.isFinite(value.getAsNumber()) ? NumberValue.zero() : value);
            }
            return result.value();
        });
        bind.accept(EXECUTE_SCOPE, (Function<Object>) (context, arguments) -> {
            @SuppressWarnings("unchecked")
            final Function<Object> body = (Function<Object>) arguments.next().eval();
            return body.evaluate(context);
        });
        bind.accept(COALESCE, (Function<Object>) (_, arguments) -> {
            final Function.Argument left = arguments.next();
            final Function.Argument right = arguments.next();
            try {
                return left.eval();
            } catch (final FlowSignal signal) {
                if (signal.kind != FlowKind.UNDEFINED) {
                    throw signal;
                }
                result.set(NumberValue.zero());
                return right.eval();
            }
        });
        bind.accept(RETURN, (Function<Object>) (_, arguments) -> {
            throw new FlowSignal(FlowKind.RETURN, arguments.next().eval());
        });
        bind.accept(BREAK, (Function<Object>) (_, _) -> {
            throw FlowSignal.BREAK;
        });
        bind.accept(CONTINUE, (Function<Object>) (_, _) -> {
            throw FlowSignal.CONTINUE;
        });
        bind.accept(LOOP, (Function<Object>) (context, arguments) -> {
            float remaining = arguments.next().eval().getAsNumber();
            final Value body = arguments.next().eval();
            while (remaining > 0F) {
                if (!runtime.iteration(context, body)) {
                    break;
                }
                // The native VM compares the float remainder with zero and subtracts one.
                remaining -= 1F;
            }
            return result.value();
        });
        bind.accept(FOR_EACH, (Function<Object>) (context, arguments) -> {
            final AccessExpression target = (AccessExpression) arguments.next().expression();
            final Value source = arguments.next().eval();
            final Value body = arguments.next().eval();
            if (source instanceof ArrayValue array) {
                for (final Value value : array.values()) {
                    if (context.eval(target.object()) instanceof MutableObjectBinding binding) {
                        binding.set(target.property(), value);
                    }
                    if (!runtime.iteration(context, body)) {
                        break;
                    }
                }
            }
            return NumberValue.zero();
        });
        return functions;
    }

    /** Runs one expression list with a fresh loop budget. The scope must already expose {@link #functions}. */
    Value evaluate(final Scope scope, final List<Expression> expressions, final Result result) {
        this.remaining = LOOP_LIMIT;
        final ExpressionInterpreter<Void> evaluator = new ExpressionInterpreter<>(null, scope);
        evaluator.warnOnReflectiveFunctionUsage(false);
        Value value = NumberValue.zero();
        try {
            for (final Expression expression : expressions) {
                value = expression.visit(evaluator);
            }
            return value;
        } catch (final FlowSignal signal) {
            if (signal.kind == FlowKind.UNDEFINED || signal.kind == FlowKind.LIMIT) {
                result.set(NumberValue.zero());
            }
            return signal.value;
        }
    }

    private static Value requireProperty(final ObjectValue object, final String name) {
        final var property = object.getProperty(name);
        if (property == null) {
            throw FlowSignal.UNDEFINED;
        }
        return property.value();
    }

    @SuppressWarnings("unchecked")
    private boolean iteration(final ExecutionContext<Object> context, final Value body) {
        // Preserve the host budget across all nested loops and entity contexts.
        if (this.remaining-- <= 0) {
            throw FlowSignal.LIMIT;
        }
        try {
            ((Function<Object>) body).evaluate(context);
            return true;
        } catch (final FlowSignal signal) {
            return switch (signal.kind) {
                case BREAK -> false;
                case CONTINUE -> true;
                default -> throw signal;
            };
        }
    }

    /** Keep the selected variable slot live while expression operands receive value snapshots. */
    static final class Result {

        private Value value = NumberValue.zero();
        // A property read keeps its reference, so a later store sees the property's current value.
        private Supplier<Value> reference;

        private void set(final Value value) {
            this.value = value;
            this.reference = null;
        }

        private Value value() {
            return this.reference != null ? this.reference.get() : this.value;
        }

        void reset() {
            this.set(NumberValue.zero());
        }

    }

    private enum FlowKind {
        RETURN, BREAK, CONTINUE, LIMIT, UNDEFINED
    }

    private static final class FlowSignal extends RuntimeException {

        private static final FlowSignal BREAK = new FlowSignal(FlowKind.BREAK, NumberValue.zero());
        private static final FlowSignal CONTINUE = new FlowSignal(FlowKind.CONTINUE, NumberValue.zero());
        private static final FlowSignal UNDEFINED = new FlowSignal(FlowKind.UNDEFINED, NumberValue.zero());
        private static final FlowSignal LIMIT = new FlowSignal(FlowKind.LIMIT, NumberValue.zero());
        private final FlowKind kind;
        private final Value value;

        private FlowSignal(final FlowKind kind, final Value value) {
            super(null, null, false, false);
            this.kind = kind;
            this.value = value;
        }

    }

}
