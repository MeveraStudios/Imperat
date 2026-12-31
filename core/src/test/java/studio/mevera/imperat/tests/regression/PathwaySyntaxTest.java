package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.concurrent.atomic.AtomicInteger;

class PathwaySyntaxTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "ping",
            "pong",
            "home set-default base",
            "home sd base",
            "my-warp",
            "mw",
    })
    void registersTheSyntax(String line) {
        var imperat = TestImperatConfig.builder().build();
        var command = new Commands();
        imperat.registerCommand(command);

        imperat.execute(new TestCommandSource(System.out), line);

        assertEquals(1, command.runs.get(), line);
    }

    /** An error message walks up the parents, so a circle of them would never end. */
    @ParameterizedTest
    @ValueSource(classes = {Shop.class, ShopWithClasses.class})
    void pathwaysThatShareLiteralsLeaveTheirParentsInPlace(Class<?> shopClass) throws ReflectiveOperationException {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(shopClass.getConstructor().newInstance());

        var shop = imperat.getCommand("shop");
        var item = shop.getSubCommand("item", false);
        assertThat(shop.getParent()).isNull();
        assertThat(item.getParent()).isSameAs(shop);
        assertThat(item.getSubCommands()).extracting(Command::getName).containsExactlyInAnyOrder("sell", "buy");
        assertThat(item.getSubCommands()).allSatisfy(sub -> assertThat(sub.getParent()).isSameAs(item));

        for (String line : new String[]{"shop item", "shop item sell", "shop item buy", "shop item sell a 1 b"}) {
            var error = imperat.execute(new TestCommandSource(System.out), line).getError();
            assertThat(error).as(line).isInstanceOf(InvalidSyntaxException.class);
        }
    }

    public static final class Shop {

        @PathwayCommand("shop item sell <item>")
        @ParseOrder(1)
        public void sell(TestCommandSource source, String item) {
        }

        @PathwayCommand("shop item sell <item> <price>")
        @ParseOrder(2)
        public void sell(TestCommandSource source, String item, int price) {
        }

        @PathwayCommand("shop item buy <item>")
        @ParseOrder(3)
        public void buy(TestCommandSource source, String item) {
        }
    }

    @RootCommand("shop")
    public static final class ShopWithClasses {

        @PathwayCommand("shop item sell <item>")
        public void sell(TestCommandSource source, String item) {
        }

        @SubCommand("item")
        public static final class Item {

            @SubCommand("buy")
            public void buy(TestCommandSource source, String item) {
            }
        }
    }

    public static final class Commands {

        final AtomicInteger runs = new AtomicInteger();

        @PathwayCommand("ping|pong")
        public void ping(TestCommandSource source) {
            runs.incrementAndGet();
        }

        @PathwayCommand("home  set-default|sd <name>")
        public void setDefault(TestCommandSource source, String name) {
            runs.incrementAndGet();
        }

        @PathwayCommand("my-warp|mw")
        public void warp(TestCommandSource source) {
            runs.incrementAndGet();
        }
    }
}
