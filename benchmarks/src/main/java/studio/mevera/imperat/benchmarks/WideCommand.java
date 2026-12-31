package studio.mevera.imperat.benchmarks;

import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;

/**
 * A command with 100 sibling subcommands, sub00 to sub99. They are written out because a plugin registers such a
 * command as a class, and because the annotation parser is part of what {@link RegistrationBenchmark} measures.
 */
@RootCommand("wide")
public final class WideCommand {

    static final int SUBCOMMANDS = 100;

    String subcommand;
    int amount;

    private void received(String subcommand, int amount) {
        this.subcommand = subcommand;
        this.amount = amount;
    }

    // @formatter:off
    @SubCommand("sub00") public void sub00(BenchmarkSource source, @Named("amount") int amount) { received("sub00", amount); }
    @SubCommand("sub01") public void sub01(BenchmarkSource source, @Named("amount") int amount) { received("sub01", amount); }
    @SubCommand("sub02") public void sub02(BenchmarkSource source, @Named("amount") int amount) { received("sub02", amount); }
    @SubCommand("sub03") public void sub03(BenchmarkSource source, @Named("amount") int amount) { received("sub03", amount); }
    @SubCommand("sub04") public void sub04(BenchmarkSource source, @Named("amount") int amount) { received("sub04", amount); }
    @SubCommand("sub05") public void sub05(BenchmarkSource source, @Named("amount") int amount) { received("sub05", amount); }
    @SubCommand("sub06") public void sub06(BenchmarkSource source, @Named("amount") int amount) { received("sub06", amount); }
    @SubCommand("sub07") public void sub07(BenchmarkSource source, @Named("amount") int amount) { received("sub07", amount); }
    @SubCommand("sub08") public void sub08(BenchmarkSource source, @Named("amount") int amount) { received("sub08", amount); }
    @SubCommand("sub09") public void sub09(BenchmarkSource source, @Named("amount") int amount) { received("sub09", amount); }
    @SubCommand("sub10") public void sub10(BenchmarkSource source, @Named("amount") int amount) { received("sub10", amount); }
    @SubCommand("sub11") public void sub11(BenchmarkSource source, @Named("amount") int amount) { received("sub11", amount); }
    @SubCommand("sub12") public void sub12(BenchmarkSource source, @Named("amount") int amount) { received("sub12", amount); }
    @SubCommand("sub13") public void sub13(BenchmarkSource source, @Named("amount") int amount) { received("sub13", amount); }
    @SubCommand("sub14") public void sub14(BenchmarkSource source, @Named("amount") int amount) { received("sub14", amount); }
    @SubCommand("sub15") public void sub15(BenchmarkSource source, @Named("amount") int amount) { received("sub15", amount); }
    @SubCommand("sub16") public void sub16(BenchmarkSource source, @Named("amount") int amount) { received("sub16", amount); }
    @SubCommand("sub17") public void sub17(BenchmarkSource source, @Named("amount") int amount) { received("sub17", amount); }
    @SubCommand("sub18") public void sub18(BenchmarkSource source, @Named("amount") int amount) { received("sub18", amount); }
    @SubCommand("sub19") public void sub19(BenchmarkSource source, @Named("amount") int amount) { received("sub19", amount); }
    @SubCommand("sub20") public void sub20(BenchmarkSource source, @Named("amount") int amount) { received("sub20", amount); }
    @SubCommand("sub21") public void sub21(BenchmarkSource source, @Named("amount") int amount) { received("sub21", amount); }
    @SubCommand("sub22") public void sub22(BenchmarkSource source, @Named("amount") int amount) { received("sub22", amount); }
    @SubCommand("sub23") public void sub23(BenchmarkSource source, @Named("amount") int amount) { received("sub23", amount); }
    @SubCommand("sub24") public void sub24(BenchmarkSource source, @Named("amount") int amount) { received("sub24", amount); }
    @SubCommand("sub25") public void sub25(BenchmarkSource source, @Named("amount") int amount) { received("sub25", amount); }
    @SubCommand("sub26") public void sub26(BenchmarkSource source, @Named("amount") int amount) { received("sub26", amount); }
    @SubCommand("sub27") public void sub27(BenchmarkSource source, @Named("amount") int amount) { received("sub27", amount); }
    @SubCommand("sub28") public void sub28(BenchmarkSource source, @Named("amount") int amount) { received("sub28", amount); }
    @SubCommand("sub29") public void sub29(BenchmarkSource source, @Named("amount") int amount) { received("sub29", amount); }
    @SubCommand("sub30") public void sub30(BenchmarkSource source, @Named("amount") int amount) { received("sub30", amount); }
    @SubCommand("sub31") public void sub31(BenchmarkSource source, @Named("amount") int amount) { received("sub31", amount); }
    @SubCommand("sub32") public void sub32(BenchmarkSource source, @Named("amount") int amount) { received("sub32", amount); }
    @SubCommand("sub33") public void sub33(BenchmarkSource source, @Named("amount") int amount) { received("sub33", amount); }
    @SubCommand("sub34") public void sub34(BenchmarkSource source, @Named("amount") int amount) { received("sub34", amount); }
    @SubCommand("sub35") public void sub35(BenchmarkSource source, @Named("amount") int amount) { received("sub35", amount); }
    @SubCommand("sub36") public void sub36(BenchmarkSource source, @Named("amount") int amount) { received("sub36", amount); }
    @SubCommand("sub37") public void sub37(BenchmarkSource source, @Named("amount") int amount) { received("sub37", amount); }
    @SubCommand("sub38") public void sub38(BenchmarkSource source, @Named("amount") int amount) { received("sub38", amount); }
    @SubCommand("sub39") public void sub39(BenchmarkSource source, @Named("amount") int amount) { received("sub39", amount); }
    @SubCommand("sub40") public void sub40(BenchmarkSource source, @Named("amount") int amount) { received("sub40", amount); }
    @SubCommand("sub41") public void sub41(BenchmarkSource source, @Named("amount") int amount) { received("sub41", amount); }
    @SubCommand("sub42") public void sub42(BenchmarkSource source, @Named("amount") int amount) { received("sub42", amount); }
    @SubCommand("sub43") public void sub43(BenchmarkSource source, @Named("amount") int amount) { received("sub43", amount); }
    @SubCommand("sub44") public void sub44(BenchmarkSource source, @Named("amount") int amount) { received("sub44", amount); }
    @SubCommand("sub45") public void sub45(BenchmarkSource source, @Named("amount") int amount) { received("sub45", amount); }
    @SubCommand("sub46") public void sub46(BenchmarkSource source, @Named("amount") int amount) { received("sub46", amount); }
    @SubCommand("sub47") public void sub47(BenchmarkSource source, @Named("amount") int amount) { received("sub47", amount); }
    @SubCommand("sub48") public void sub48(BenchmarkSource source, @Named("amount") int amount) { received("sub48", amount); }
    @SubCommand("sub49") public void sub49(BenchmarkSource source, @Named("amount") int amount) { received("sub49", amount); }
    @SubCommand("sub50") public void sub50(BenchmarkSource source, @Named("amount") int amount) { received("sub50", amount); }
    @SubCommand("sub51") public void sub51(BenchmarkSource source, @Named("amount") int amount) { received("sub51", amount); }
    @SubCommand("sub52") public void sub52(BenchmarkSource source, @Named("amount") int amount) { received("sub52", amount); }
    @SubCommand("sub53") public void sub53(BenchmarkSource source, @Named("amount") int amount) { received("sub53", amount); }
    @SubCommand("sub54") public void sub54(BenchmarkSource source, @Named("amount") int amount) { received("sub54", amount); }
    @SubCommand("sub55") public void sub55(BenchmarkSource source, @Named("amount") int amount) { received("sub55", amount); }
    @SubCommand("sub56") public void sub56(BenchmarkSource source, @Named("amount") int amount) { received("sub56", amount); }
    @SubCommand("sub57") public void sub57(BenchmarkSource source, @Named("amount") int amount) { received("sub57", amount); }
    @SubCommand("sub58") public void sub58(BenchmarkSource source, @Named("amount") int amount) { received("sub58", amount); }
    @SubCommand("sub59") public void sub59(BenchmarkSource source, @Named("amount") int amount) { received("sub59", amount); }
    @SubCommand("sub60") public void sub60(BenchmarkSource source, @Named("amount") int amount) { received("sub60", amount); }
    @SubCommand("sub61") public void sub61(BenchmarkSource source, @Named("amount") int amount) { received("sub61", amount); }
    @SubCommand("sub62") public void sub62(BenchmarkSource source, @Named("amount") int amount) { received("sub62", amount); }
    @SubCommand("sub63") public void sub63(BenchmarkSource source, @Named("amount") int amount) { received("sub63", amount); }
    @SubCommand("sub64") public void sub64(BenchmarkSource source, @Named("amount") int amount) { received("sub64", amount); }
    @SubCommand("sub65") public void sub65(BenchmarkSource source, @Named("amount") int amount) { received("sub65", amount); }
    @SubCommand("sub66") public void sub66(BenchmarkSource source, @Named("amount") int amount) { received("sub66", amount); }
    @SubCommand("sub67") public void sub67(BenchmarkSource source, @Named("amount") int amount) { received("sub67", amount); }
    @SubCommand("sub68") public void sub68(BenchmarkSource source, @Named("amount") int amount) { received("sub68", amount); }
    @SubCommand("sub69") public void sub69(BenchmarkSource source, @Named("amount") int amount) { received("sub69", amount); }
    @SubCommand("sub70") public void sub70(BenchmarkSource source, @Named("amount") int amount) { received("sub70", amount); }
    @SubCommand("sub71") public void sub71(BenchmarkSource source, @Named("amount") int amount) { received("sub71", amount); }
    @SubCommand("sub72") public void sub72(BenchmarkSource source, @Named("amount") int amount) { received("sub72", amount); }
    @SubCommand("sub73") public void sub73(BenchmarkSource source, @Named("amount") int amount) { received("sub73", amount); }
    @SubCommand("sub74") public void sub74(BenchmarkSource source, @Named("amount") int amount) { received("sub74", amount); }
    @SubCommand("sub75") public void sub75(BenchmarkSource source, @Named("amount") int amount) { received("sub75", amount); }
    @SubCommand("sub76") public void sub76(BenchmarkSource source, @Named("amount") int amount) { received("sub76", amount); }
    @SubCommand("sub77") public void sub77(BenchmarkSource source, @Named("amount") int amount) { received("sub77", amount); }
    @SubCommand("sub78") public void sub78(BenchmarkSource source, @Named("amount") int amount) { received("sub78", amount); }
    @SubCommand("sub79") public void sub79(BenchmarkSource source, @Named("amount") int amount) { received("sub79", amount); }
    @SubCommand("sub80") public void sub80(BenchmarkSource source, @Named("amount") int amount) { received("sub80", amount); }
    @SubCommand("sub81") public void sub81(BenchmarkSource source, @Named("amount") int amount) { received("sub81", amount); }
    @SubCommand("sub82") public void sub82(BenchmarkSource source, @Named("amount") int amount) { received("sub82", amount); }
    @SubCommand("sub83") public void sub83(BenchmarkSource source, @Named("amount") int amount) { received("sub83", amount); }
    @SubCommand("sub84") public void sub84(BenchmarkSource source, @Named("amount") int amount) { received("sub84", amount); }
    @SubCommand("sub85") public void sub85(BenchmarkSource source, @Named("amount") int amount) { received("sub85", amount); }
    @SubCommand("sub86") public void sub86(BenchmarkSource source, @Named("amount") int amount) { received("sub86", amount); }
    @SubCommand("sub87") public void sub87(BenchmarkSource source, @Named("amount") int amount) { received("sub87", amount); }
    @SubCommand("sub88") public void sub88(BenchmarkSource source, @Named("amount") int amount) { received("sub88", amount); }
    @SubCommand("sub89") public void sub89(BenchmarkSource source, @Named("amount") int amount) { received("sub89", amount); }
    @SubCommand("sub90") public void sub90(BenchmarkSource source, @Named("amount") int amount) { received("sub90", amount); }
    @SubCommand("sub91") public void sub91(BenchmarkSource source, @Named("amount") int amount) { received("sub91", amount); }
    @SubCommand("sub92") public void sub92(BenchmarkSource source, @Named("amount") int amount) { received("sub92", amount); }
    @SubCommand("sub93") public void sub93(BenchmarkSource source, @Named("amount") int amount) { received("sub93", amount); }
    @SubCommand("sub94") public void sub94(BenchmarkSource source, @Named("amount") int amount) { received("sub94", amount); }
    @SubCommand("sub95") public void sub95(BenchmarkSource source, @Named("amount") int amount) { received("sub95", amount); }
    @SubCommand("sub96") public void sub96(BenchmarkSource source, @Named("amount") int amount) { received("sub96", amount); }
    @SubCommand("sub97") public void sub97(BenchmarkSource source, @Named("amount") int amount) { received("sub97", amount); }
    @SubCommand("sub98") public void sub98(BenchmarkSource source, @Named("amount") int amount) { received("sub98", amount); }
    @SubCommand("sub99") public void sub99(BenchmarkSource source, @Named("amount") int amount) { received("sub99", amount); }
    // @formatter:on
}
