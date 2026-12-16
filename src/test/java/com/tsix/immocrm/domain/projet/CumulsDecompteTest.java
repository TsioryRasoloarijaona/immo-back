package com.tsix.immocrm.domain.projet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Cumuls de « Résultat du décompte » — FEATURE-imp3-impression-decomptes.md R4, décisions 4 et 9 ; formules :
 * EXPLORATION-imp3-decomptes.md §1. TVA du lot 20 % : {@code HT(t) = t / 1,2}, {@code TVA(t) = t − HT(t)}.
 * Contrat (appelé par réflexion pour compiler avant le code) :
 * <pre>
 *   public record CumulsDecompte(Montant cumul, Montant retenuesRemboursables, Montant retenuesNonRemboursables,
 *       Montant totalRetenues, Montant cumulApresRetenue, Montant cumulPrecedentApresRetenue, Montant cumulExtras,
 *       BigDecimal avancement)
 *   public record Montant(BigDecimal ht, BigDecimal tva, BigDecimal ttc)              // imbriqué
 *   public record Decompte(int numero, BigDecimal ttc, BigDecimal garantie, BigDecimal dec, BigDecimal trc,
 *       BigDecimal prorata, BigDecimal extrasTtc, BigDecimal lignesHT)                // imbriqué ; NULL = 0
 *   public static CumulsDecompte calculer(List&lt;Decompte&gt; decomptesDuLot, int numero, BigDecimal tvaLot,
 *       BigDecimal baseMarcheHT)
 * </pre>
 * Données :
 * <pre>
 *   D1 (n° 1) : TTC 1 200, RG 120, DEC 12, TRC/prorata NULL, extras TTC 0,   lignes HT 1 000
 *   D2 (n° 2) : TTC 2 400, RG 240, DEC 24, TRC/prorata 0,    extras TTC 360, lignes HT 2 000
 *   D3 (n° 3) : TTC 6 000, RG 600, DEC 60, TRC 6, prorata 6, extras TTC 120, lignes HT 5 000 (postérieur : exclu pour n = 2)
 *   base du marché HT 10 000
 * </pre>
 */
class CumulsDecompteTest {

    private static final String PAQUET = "com.tsix.immocrm.domain.projet.";
    private static final String CUMULS = PAQUET + "CumulsDecompte";
    private static final BigDecimal TVA_LOT = new BigDecimal("0.2");
    private static final BigDecimal BASE_MARCHE_HT = new BigDecimal("10000");

    private List<Object> lot;

    @BeforeEach
    void setUp() throws Exception {
        Object d1 = decompte(1, "1200", "120", "12", null, null, "0", "1000");
        Object d2 = decompte(2, "2400", "240", "24", "0", "0", "360", "2000");
        Object d3 = decompte(3, "6000", "600", "60", "6", "6", "120", "5000");
        // Ordre de liste volontairement mélangé : seul le numéro (Sorting) borne les cumuls.
        lot = List.of(d3, d1, d2);
    }

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private static Object decompte(int numero, String ttc, String garantie, String dec, String trc, String prorata,
                                   String extrasTtc, String lignesHT) throws ReflectiveOperationException {
        Class<?> type = Class.forName(CUMULS + "$Decompte");
        return type.getConstructor(int.class, BigDecimal.class, BigDecimal.class, BigDecimal.class, BigDecimal.class,
                        BigDecimal.class, BigDecimal.class, BigDecimal.class)
                .newInstance(numero, bd(ttc), bd(garantie), bd(dec), bd(trc), bd(prorata), bd(extrasTtc), bd(lignesHT));
    }

    private Object calculer(int numero, BigDecimal base) throws ReflectiveOperationException {
        return Class.forName(CUMULS).getMethod("calculer", List.class, int.class, BigDecimal.class, BigDecimal.class)
                .invoke(null, lot, numero, TVA_LOT, base);
    }

    private Object calculer(int numero) throws ReflectiveOperationException {
        return calculer(numero, BASE_MARCHE_HT);
    }

    private static Object lire(Object objet, String composante) throws ReflectiveOperationException {
        return objet.getClass().getMethod(composante).invoke(objet);
    }

    private static void verifier(Object cumuls, String composante, String ht, String tva, String ttc)
            throws ReflectiveOperationException {
        Object m = lire(cumuls, composante);
        BigDecimal mHt = (BigDecimal) lire(m, "ht");
        BigDecimal mTva = (BigDecimal) lire(m, "tva");
        BigDecimal mTtc = (BigDecimal) lire(m, "ttc");
        assertAll(
                () -> assertThat(mHt).as(composante + " HT").isEqualByComparingTo(ht),
                () -> assertThat(mTva).as(composante + " TVA").isEqualByComparingTo(tva),
                () -> assertThat(mTtc).as(composante + " TTC").isEqualByComparingTo(ttc));
    }

    // Décision 4 « Cumul Actuel » : Σ AmountTTC (Sorting ≤ n) = 1 200 + 2 400 ; HT = 3 600 / 1,2.
    @Test
    void r4_cumulActuel_sommeDesDecomptesJusquAN_htTvaParTauxDuLot() throws Exception {
        verifier(calculer(2), "cumul", "3000", "600", "3600");
    }

    // Décision 4 : remboursables = RG cumulée (120 + 240) ; non remboursables = DEC + TRC + prorata (12 + 24) ; NULL = 0.
    @Test
    void r4_retenuesCumulees_remboursablesEtNonRemboursables() throws Exception {
        Object c = calculer(2);

        verifier(c, "retenuesRemboursables", "300", "60", "360");
        verifier(c, "retenuesNonRemboursables", "30", "6", "36");
    }

    // Décision 4 « Total retenues » : les quatre retenues cumulées, sans forfaitaires = 360 + 36.
    @Test
    void r4_totalRetenues_quatreRetenuesCumulees() throws Exception {
        verifier(calculer(2), "totalRetenues", "330", "66", "396");
    }

    // Décision 4 « Cumul actuel après retenue » = Cumul Actuel − Total retenues = 3 600 − 396.
    @Test
    void r4_cumulActuelApresRetenue_cumulMoinsTotalRetenues() throws Exception {
        verifier(calculer(2), "cumulApresRetenue", "2670", "534", "3204");
    }

    // Décision 4 « Cumul précédent après retenue » = même valeur pour n − 1 : 1 200 − (120 + 12) = 1 068.
    @Test
    void r4_cumulPrecedentApresRetenue_valeurDuDecompteNMoinsUn() throws Exception {
        verifier(calculer(2), "cumulPrecedentApresRetenue", "890", "178", "1068");
    }

    // Décision 4 : premier décompte du lot → cumul précédent après retenue = 0 ; cumul et après-retenue de D1 seul.
    @Test
    void r4_cumulPrecedentApresRetenue_zeroPourLePremierDecompte() throws Exception {
        Object c = calculer(1);

        verifier(c, "cumulPrecedentApresRetenue", "0", "0", "0");
        verifier(c, "cumul", "1000", "200", "1200");
        verifier(c, "cumulApresRetenue", "890", "178", "1068");
    }

    // Décision 4 « Cumul travaux supplémentaires » : Σ extras TTC (Sorting ≤ n) = 0 + 360 (D3 exclu).
    @Test
    void r4_cumulTravauxSupplementaires_sommeJusquAN() throws Exception {
        verifier(calculer(2), "cumulExtras", "300", "60", "360");
    }

    // Décision 4 / exploration §1 « Avancement » : Σ lignes HT (Sorting ≤ n) / base du marché HT = 3 000 / 10 000.
    @Test
    void r4_avancement_lignesHtCumuleesSurBaseDuMarche() throws Exception {
        assertThat((BigDecimal) lire(calculer(2), "avancement")).isEqualByComparingTo("0.3");
    }

    // Exploration §1 : base du marché nulle → avancement 0 (IIF(base = 0, 0, …)).
    @Test
    void r4_avancement_zeroSiBaseNulle() throws Exception {
        assertThat((BigDecimal) lire(calculer(2, BigDecimal.ZERO), "avancement")).isEqualByComparingTo("0");
    }
}
