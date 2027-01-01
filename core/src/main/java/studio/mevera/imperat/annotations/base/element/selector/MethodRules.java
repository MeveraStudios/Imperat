package studio.mevera.imperat.annotations.base.element.selector;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.util.TypeUtility;
import studio.mevera.imperat.util.TypeWrap;

import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.Arrays;

public interface MethodRules {

    Rule<MethodElement> IS_PUBLIC = Rule.buildForMethod()
                                            .condition((imperat, registry, method) -> Modifier.isPublic(method.getModifiers()))
                                            .failure((registry, method) -> {
                                                throw methodError(method, "must be public!");
                                            })
                                            .build();

    Rule<MethodElement> IS_PROCESSOR = Rule.buildForMethod()
                                               .condition((imperat, registry, method) -> {
                                                   ParameterElement parameterElement = method.getParameterAt(0);
                                                   if (parameterElement == null) {
                                                       return false;
                                                   }
                                                   return method.isAnnotationPresent(Processor.class) &&
                                                                  CommandContext.class.isAssignableFrom(parameterElement.getElement().getType());
                                               })
                                               .build();

    Rule<MethodElement> HAS_KNOWN_SENDER = Rule.buildForMethod()
                                                   .condition((imperat, registry, method) -> {
                                                       ParameterElement parameterElement = method.getParameterAt(0);
                                                       if (parameterElement == null) {
                                                           return false;
                                                       }
                                                       // v4: `canBeSender` covers S + its CommandSource
                                                       // supertypes. For types like `Player` /
                                                       // `OfflinePlayer` that are derived-source views
                                                       // (the user wants `@Execute void cmd(Player p, ...)`),
                                                       // they opt in via a SourceProvider or a
                                                       // ContextArgumentProvider — both resolve at
                                                       // param-injection time via
                                                       // ExecutionContextImpl.provideSource. Recognising
                                                       // either registration here lets the rule keep
                                                       // the @Execute method valid.
                                                       Type t = parameterElement.getType();
                                                       return imperat.canBeSender(t)
                                                                      || imperat.config().getSourceProvider(t) != null
                                                                      || imperat.config().getContextArgumentProvider(t) != null;
                                                   })
                                                   .build();


    Rule<MethodElement> HAS_A_MAIN_ANNOTATION = Rule.buildForMethod()
                                                        .condition((imperat, registry, element) -> {
                                                            long count = Arrays.stream(element.getDeclaredAnnotations())
                                                                                 .filter(annotation -> registry.isEntryPointAnnotation(
                                                                                         annotation.annotationType())).count();
                                                            return count > 0;
                                                        })
                                                        .failure((registry, element) -> {
                                                            throw methodError(element, "doesn't have any main annotations!");
                                                        })
                                                        .build();

    Rule<MethodElement> HAS_EXCEPTION_HANDLER_ANNOTATION = Rule.<MethodElement>builder()
                                                                   .condition((imp, parser, methodElement) -> {
                                                                       return methodElement.getDeclaredAnnotation(ExceptionHandler.class) != null;
                                                                   })
                                                                   .build();

    Rule<MethodElement> HAS_EXCEPTION_HANDLER_PARAMS_IN_ORDER = Rule.<MethodElement>builder()
                                                                        .condition((imp, parser, methodElement) -> {
                                                                            var params = methodElement.getParameters();
                                                                            if (params.size() != 2) {
                                                                                return false;
                                                                            }

                                                                            var first = params.get(0);
                                                                            var second = params.get(1);
                                                                            return TypeWrap.of(first.getElement().getType())
                                                                                           .isSubtypeOf(Throwable.class) &&
                                                                                           TypeUtility.matches(second.getElement().getType(),
                                                                                                   CommandContext.class);
                                                                        })
                                                                        .build();

    @NotNull
    static IllegalStateException methodError(@NotNull MethodElement element, String msg) {
        ClassElement parent = element.getParent();

        return new IllegalStateException(
                String.format("Method '%s' In class '%s' " + msg,
                        element.getElement().getName(), parent.getElement().getName()
                )
        );
    }
}
