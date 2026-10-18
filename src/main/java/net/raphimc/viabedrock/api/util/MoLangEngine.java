/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.util;

import org.redlance.mocha.parser.ast.Expression;
import org.redlance.mocha.runtime.Scope;
import org.redlance.mocha.runtime.value.MutableObjectBinding;
import org.redlance.mocha.runtime.value.Value;
import org.redlance.mocha.runtime.value.NumberValue;
import org.redlance.mocha.runtime.value.Function;
import org.redlance.mocha.runtime.value.ObjectProperty;
import org.redlance.mocha.runtime.value.ObjectValue;

import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

@SuppressWarnings("UnstableApiUsage")
public final class MoLangEngine {

    public static void bindPropertyQueries(final MutableObjectBinding queries, final Map<String, Object> properties) {
        queries.set("has_property", (Function<Object>) (context, arguments) -> Value.of(arguments.length() > 0 && properties.containsKey(arguments.next().eval().getAsString())));
        queries.set("property", (Function<Object>) (context, arguments) -> arguments.length() == 0 ? NumberValue.zero() : Value.of(properties.getOrDefault(arguments.next().eval().getAsString(), 0)));
    }

    public static void runPreAnimation(final Scope scope, final List<String> expressions) throws IOException {
        for (String expression : expressions) {
            eval(scope, expression);
        }
    }

    public static Value eval(final Scope scope, final String expression) throws IOException {
        return eval(scope, parse(expression));
    }

    public static Value eval(final Scope scope, final List<Expression> expressions) {
        // A single evaluation cannot observe later scope changes, so it reads the caller scope directly.
        return new Evaluation(scope, false).eval(expressions);
    }

    /** Creates a caller-owned group sharing temporary variables and the VM result slot over a scope snapshot. */
    public static Evaluation createEvaluation(final Scope scope) {
        return new Evaluation(scope.copy(), false);
    }

    /**
     * Creates a caller-owned evaluator over the live scope. Each call behaves like {@link #eval(Scope, List)},
     * with fresh temporary variables and result slot, but reuses the bindings that eval would build per call.
     */
    public static Evaluation createReusableEvaluation(final Scope scope) {
        return new Evaluation(scope, true);
    }

    public static List<Expression> parse(final String expression) throws IOException {
        return compile(MoLangParser.parse(expression));
    }

    /** Compiles parsed source after consumer-specific validation and query binding. */
    public static List<Expression> compile(final List<Expression> expressions) throws IOException {
        return MoLangControlFlow.lower(expressions);
    }

    public static List<Expression> parse(final Reader reader) throws IOException {
        final StringBuilder source = new StringBuilder();
        final char[] buffer = new char[1024];
        int length;
        while ((length = reader.read(buffer)) != -1) {
            source.append(buffer, 0, length);
        }
        return parse(source.toString());
    }

    private MoLangEngine() {
    }

    /** Caller-owned compiled source. Evaluation state always belongs to the supplied scope. */
    public static final class CompiledExpressions {

        private final Map<String, List<Expression>> expressions = new HashMap<>();
        // Bedrock rejects invalid source once when it loads and skips it afterwards.
        private final Map<String, IOException> failures = new HashMap<>();

        public Value eval(final Scope scope, final String source) throws IOException {
            List<Expression> compiled = this.expressions.get(source);
            if (compiled == null) {
                final IOException failure = this.failures.get(source);
                if (failure != null) {
                    throw failure;
                }
                try {
                    compiled = List.copyOf(parse(source));
                } catch (final IOException invalid) {
                    this.failures.put(source, invalid);
                    throw invalid;
                }
                this.expressions.put(source, compiled);
            }
            return MoLangEngine.eval(scope, compiled);
        }

        /** Runs every valid statement list and reports each invalid one only the first time it is seen. */
        public void runPreAnimation(final Scope scope, final List<String> sources) throws IOException {
            IOException firstFailure = null;
            for (String source : sources) {
                if (this.failures.containsKey(source)) {
                    continue;
                }
                try {
                    this.eval(scope, source);
                } catch (final IOException invalid) {
                    if (firstFailure == null) {
                        firstFailure = invalid;
                    }
                }
            }
            if (firstFailure != null) {
                throw firstFailure;
            }
        }

    }

    public static final class Evaluation {

        private final Layer scope;
        private final MoLangControlFlow runtime = new MoLangControlFlow();
        private final MoLangControlFlow.Result result = new MoLangControlFlow.Result();
        private final boolean isolated;

        private Evaluation(final Scope scope, final boolean isolated) {
            this.isolated = isolated;
            final Map<String, ObjectProperty> functions = this.runtime.functions(this.result);
            functions.put(MoLangControlFlow.EQUAL, ObjectProperty.property((Function<Object>) (context, arguments) -> {
                final Value left = arguments.next().eval();
                final Value right = arguments.next().eval();
                final boolean equal = left != null && right != null && (left.isString() || right.isString()
                    ? left.isString() && right.isString() && left.getAsString().equals(right.getAsString())
                    : left.getAsNumber() == right.getAsNumber());
                return Value.of(equal);
            }, false));
            this.scope = new Layer(scope, functions);
        }

        public Value eval(final String expression) throws IOException {
            return this.eval(parse(expression));
        }

        public Value eval(final List<Expression> expressions) {
            if (this.isolated) {
                this.scope.temp = null;
                this.result.reset();
            }
            return this.runtime.evaluate(this.scope, expressions, this.result);
        }

        public Value eval(final List<Expression> expressions, final float current) {
            this.scope.current = ObjectProperty.property(NumberValue.of(current), false);
            return this.eval(expressions);
        }

    }

    /**
     * Read-only evaluation bindings over a caller scope. Copying the caller scope for every expression made
     * per-frame actor evaluation allocate and rehash every top-level binding, so group-owned names live here.
     */
    private static final class Layer implements Scope {

        private final Scope base;
        private final Map<String, ObjectProperty> functions;
        // Most expressions never touch temporary variables, so the binding is created on first use.
        private ObjectProperty temp;
        private final ObjectProperty math;
        private ObjectProperty current;

        private Layer(final Scope base, final Map<String, ObjectProperty> functions) {
            this.base = base;
            this.functions = functions;
            this.math = base.get("math") instanceof ObjectValue standard ? ObjectProperty.property(MoLangMath.extend(standard), false) : null;
        }

        private ObjectProperty temp() {
            if (this.temp == null) {
                this.temp = ObjectProperty.property(new MutableObjectBinding(), false);
            }
            return this.temp;
        }

        @Override
        public ObjectProperty getProperty(final String name) {
            final ObjectProperty local = this.local(name);
            return local != null ? local : this.base.getProperty(name);
        }

        private ObjectProperty local(final String name) {
            if (!name.isEmpty() && name.charAt(0) == '\0') {
                return this.functions.get(name);
            } else if (name.equalsIgnoreCase("t") || name.equalsIgnoreCase("temp")) {
                return this.temp();
            } else if (name.equalsIgnoreCase("math")) {
                return this.math;
            } else if (name.equalsIgnoreCase("this")) {
                return this.current;
            }
            return null;
        }

        @Override
        public boolean set(final String name, final Value value) {
            return false;
        }

        @Override
        public Map<String, ObjectProperty> entries() {
            final Map<String, ObjectProperty> entries = new HashMap<>(this.base.entries());
            entries.putAll(this.functions);
            entries.put("temp", this.temp());
            entries.put("t", this.temp());
            if (this.math != null) {
                entries.put("math", this.math);
            }
            if (this.current != null) {
                entries.put("this", this.current);
            }
            return entries;
        }

        @Override
        public Scope copy() {
            final Scope copy = Scope.create();
            this.entries().forEach((name, property) -> copy.set(name, property.value()));
            copy.readOnly(true);
            return copy;
        }

        @Override
        public void readOnly(final boolean readOnly) {
        }

        @Override
        public boolean readOnly() {
            return true;
        }

    }

}
