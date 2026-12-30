package com.example.demo.components;

import com.example.demo.ComponentCaller;

/** Butun component'leri kaydeder. Bu paketteki hicbir sinifta OpenTelemetry kodu yoktur. */
public final class AllComponents {

    /** Yuzlerce component'i temsil eden basit birimler: CMP_001 ... CMP_200 */
    public static final int GENERATED = 200;

    private AllComponents() {}

    public static void registerAll() {
        SharedServices.register();
        OrderFlow.register();
        TransferFlow.register();
        LoanFlow.register();
        CardFlow.register();
        ReportFlow.register();
        for (int i = 1; i <= GENERATED; i++) {
            String name = String.format("CMP_%03d", i);
            ComponentCaller.register(name, (op, payload) -> {
                Support.io(1, 25);
                return name + "_OK";
            });
        }
    }
}
