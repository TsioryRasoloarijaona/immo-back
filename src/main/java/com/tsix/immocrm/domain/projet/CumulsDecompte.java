package com.tsix.immocrm.domain.projet;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.function.Function;

/**
 * Cumuls de « Résultat du décompte » : décomptes du même lot de numéro ≤ n, HT / TVA au taux du lot
 * (FEATURE-imp3-impression-decomptes.md décisions 4 et 10).
 */
public record CumulsDecompte(Montant cumul, Montant retenuesRemboursables, Montant retenuesNonRemboursables,
                             Montant totalRetenues, Montant cumulApresRetenue, Montant cumulPrecedentApresRetenue,
                             Montant cumulExtras, BigDecimal avancement) {

    private static final int ECHELLE = 6;
    private static final int ECHELLE_RATIO = 12;

    public record Montant(BigDecimal ht, BigDecimal tva, BigDecimal ttc) {

        public static Montant deTtc(BigDecimal ttc, BigDecimal tvaLot) {
            BigDecimal ht = ttc.divide(BigDecimal.ONE.add(z(tvaLot)), ECHELLE, RoundingMode.HALF_UP);
            return new Montant(ht, ttc.subtract(ht), ttc);
        }
    }

    /** Un décompte du lot ; une valeur NULL compte pour 0. */
    public record Decompte(int numero, BigDecimal ttc, BigDecimal garantie, BigDecimal dec, BigDecimal trc,
                           BigDecimal prorata, BigDecimal extrasTtc, BigDecimal lignesHT) {

        BigDecimal nonRemboursables() {
            return z(dec).add(z(trc)).add(z(prorata));
        }

        BigDecimal apresRetenue() {
            return z(ttc).subtract(z(garantie)).subtract(nonRemboursables());
        }
    }

    public static CumulsDecompte calculer(List<Decompte> decomptesDuLot, int numero, BigDecimal tvaLot,
                                          BigDecimal baseMarcheHT) {
        List<Decompte> jusquA = decomptesDuLot.stream().filter(d -> d.numero() <= numero).toList();
        BigDecimal garantie = somme(jusquA, Decompte::garantie);
        BigDecimal nonRemboursables = somme(jusquA, Decompte::nonRemboursables);
        BigDecimal precedent = somme(decomptesDuLot.stream().filter(d -> d.numero() < numero).toList(),
                Decompte::apresRetenue);
        return new CumulsDecompte(Montant.deTtc(somme(jusquA, Decompte::ttc), tvaLot), Montant.deTtc(garantie, tvaLot),
                Montant.deTtc(nonRemboursables, tvaLot), Montant.deTtc(garantie.add(nonRemboursables), tvaLot),
                Montant.deTtc(somme(jusquA, Decompte::apresRetenue), tvaLot), Montant.deTtc(precedent, tvaLot),
                Montant.deTtc(somme(jusquA, Decompte::extrasTtc), tvaLot),
                avancement(somme(jusquA, Decompte::lignesHT), baseMarcheHT));
    }

    /** Seule formule de l'avancement : HT des lignes hors dépassement / base du marché HT, 0 si base nulle. */
    public static BigDecimal avancement(BigDecimal lignesHT, BigDecimal baseMarcheHT) {
        return ratio(z(lignesHT), baseMarcheHT, ECHELLE_RATIO);
    }

    /** Même formule en pourcentage arrondi à 2 décimales (colonne « Ava. % » de la liste), sans double arrondi. */
    public static BigDecimal avancementPct(BigDecimal lignesHT, BigDecimal baseMarcheHT) {
        return ratio(z(lignesHT).multiply(BigDecimal.valueOf(100)), baseMarcheHT, 2);
    }

    private static BigDecimal ratio(BigDecimal numerateur, BigDecimal base, int echelle) {
        return z(base).signum() == 0 ? BigDecimal.ZERO
                : numerateur.divide(base, echelle, RoundingMode.HALF_UP);
    }

    private static BigDecimal somme(List<Decompte> decomptes, Function<Decompte, BigDecimal> valeur) {
        return decomptes.stream().map(valeur).map(CumulsDecompte::z).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
