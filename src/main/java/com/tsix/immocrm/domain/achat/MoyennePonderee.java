package com.tsix.immocrm.domain.achat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Moyenne pondérée OMRAN des PU HT d'une ligne et écart d'un prix à elle (FEATURE-imp5c-impression-dia.md « Montants »). */
public final class MoyennePonderee {

    private static final int ECHELLE = 6;
    private static final BigDecimal QUATRE = BigDecimal.valueOf(4);
    private static final BigDecimal SIX = BigDecimal.valueOf(6);

    private MoyennePonderee() {
    }

    /** (min + 4 × moyenne arithmétique + max) / 6, prix nuls ignorés ; null si aucun prix. */
    public static BigDecimal de(Collection<BigDecimal> prix) {
        List<BigDecimal> p = prix.stream().filter(Objects::nonNull).toList();
        if (p.isEmpty()) {
            return null;
        }
        BigDecimal moyenne = p.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(p.size()), ECHELLE, RoundingMode.HALF_UP);
        return Collections.min(p).add(QUATRE.multiply(moyenne)).add(Collections.max(p))
                .divide(SIX, ECHELLE, RoundingMode.HALF_UP);
    }

    /** (PU − M) / M ; 0 si M = 0 (Div Stimulsoft) ; null si le prix ou la moyenne manque. */
    public static BigDecimal ecart(BigDecimal prix, BigDecimal moyenne) {
        if (prix == null || moyenne == null) {
            return null;
        }
        if (moyenne.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return prix.subtract(moyenne).divide(moyenne, ECHELLE, RoundingMode.HALF_UP);
    }
}
