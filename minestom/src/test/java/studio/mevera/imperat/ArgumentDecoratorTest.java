package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.minecraft.SuggestionType;
import net.minestom.server.command.builder.suggestion.SuggestionCallback;
import net.minestom.server.utils.entity.EntityFinder;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;

/** Runs on the newest Minestom too, and so finds what a new version adds to its arguments. */
final class ArgumentDecoratorTest {

    private static final SuggestionCallback COMPLETIONS = (sender, context, suggestion) -> {
    };

    /** The state of an argument, which the constructor hands over. */
    private static final Set<String> STATE = Set.of(
            "getId()", "allowSpace()", "useRemaining()",
            "getCallback()", "setCallback(ArgumentCallback)", "hasErrorCallback()",
            "getSuggestionCallback()", "setSuggestionCallback(SuggestionCallback)", "suggestionType()", "hasSuggestion()");

    /** Left out on purpose: Imperat fills in missing arguments itself. */
    private static final Set<String> DEFAULT_VALUE = Set.of(
            "isOptional()", "getDefaultValue()", "setDefaultValue(Supplier)", "setDefaultValue(Function)", "setDefaultValue(Object)");

    /** These only use the methods above. Arguments are equal if class and id are, and {@link SyntaxTree} gives out the ids. */
    private static final Set<String> DERIVED = Set.of(
            "map(Function)", "map(BiFunction)", "filter(Predicate)", "equals(Object)", "hashCode()");

    @Test
    void passesOnEveryMethodOfAnArgument() {
        Stream<String> overridable = Arrays.stream(Argument.class.getDeclaredMethods())
                                             .filter(method -> !method.isSynthetic())
                                             .filter(method -> (method.getModifiers() & (Modifier.STATIC | Modifier.FINAL | Modifier.PRIVATE)) == 0)
                                             .map(ArgumentDecoratorTest::signature);
        Set<String> passedOn = Set.copyOf(Arrays.stream(ArgumentDecorator.class.getDeclaredMethods())
                                                  .filter(method -> !method.isSynthetic())
                                                  .map(ArgumentDecoratorTest::signature).toList());

        assertThat(overridable.filter(method -> !STATE.contains(method) && !DEFAULT_VALUE.contains(method) && !DERIVED.contains(method)))
                .isNotEmpty()
                .allSatisfy(method -> assertThat(passedOn).as("the method that the decorator has to pass on").contains(method));
    }

    private static String signature(Method method) {
        return method.getName() + Arrays.stream(method.getParameterTypes()).map(Class::getSimpleName).toList()
                                          .toString().replace('[', '(').replace(']', ')');
    }

    @Test
    void hasTheStateOfTheWrappedArgument() {
        var number = ArgumentType.Integer("number").between(1, 5).setDefaultValue(3);
        number.setCallback((sender, exception) -> {
        });

        var decorator = new ArgumentDecorator<>(number, COMPLETIONS);

        assertThat(decorator.getId()).isEqualTo("number");
        assertThat(decorator.parser()).isEqualTo(number.parser());
        assertThat(decorator.nodeProperties()).isEqualTo(number.nodeProperties()).containsExactly(3, 0, 0, 0, 1, 0, 0, 0, 5);
        assertThat(decorator.getCallback()).isSameAs(number.getCallback());
        assertThat(decorator.getSuggestionCallback()).isSameAs(COMPLETIONS);
        assertThat(decorator.isOptional()).isFalse();
        assertThat(decorator.getDefaultValue()).isNull();

        var text = new ArgumentDecorator<>(ArgumentType.StringArray("text"), COMPLETIONS);
        assertThat(text.allowSpace()).isTrue();
        assertThat(text.useRemaining()).isTrue();
    }

    @Test
    void knowsHowMuchOfTheInputBelongsToTheArgument() throws ReflectiveOperationException {
        Argument<EntityFinder> entity = ArgumentType.Entity("entity");
        String input = "@e[name=\"a b\"] 5";

        int length = new ArgumentDecorator<>(entity, COMPLETIONS).inputLength(input);

        if (hasInputLength()) {
            assertThat(length).isEqualTo(Argument.class.getMethod("inputLength", String.class).invoke(entity, input)).isEqualTo(14);
        } else {
            assertThat(length).isEqualTo(-1);
        }
    }

    private static boolean hasInputLength() {
        return Arrays.stream(Argument.class.getMethods()).anyMatch(method -> method.getName().equals("inputLength"));
    }

    @Test
    void asksTheServerOnlyWhenToldTo() {
        var decorator = new ArgumentDecorator<>(ArgumentType.Integer("number"), COMPLETIONS);
        assertThat(decorator.hasSuggestion()).isFalse();

        decorator.askServer();
        assertThat(decorator.suggestionType()).isEqualTo(SuggestionType.ASK_SERVER);
    }

    @Test
    void keepsACompletionListOfTheClient() {
        var entityType = ArgumentType.EntityType("type");

        assertThat(new ArgumentDecorator<>(entityType, COMPLETIONS).suggestionType()).isEqualTo(entityType.suggestionType());
    }
}
