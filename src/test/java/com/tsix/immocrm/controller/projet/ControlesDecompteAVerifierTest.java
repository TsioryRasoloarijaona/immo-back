package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.NET;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.PRIX;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_BORDEREAU;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_DECOMPTE;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_FACTURE;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TAUX_RG;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TVA;
import static org.assertj.core.api.Assertions.assertThat;

/** Règles A_VERIFIER de FEATURE-mcp-decomptes.md (lot A) : chiffres justes, une seule chose inhabituelle. */
class ControlesDecompteAVerifierTest extends SocleControlesDecompte {

    private static final String DEPASSEMENT_MARCHE = "DEPASSEMENT_MARCHE";
    private static final String RG_CUMULEE = "RG_CUMULEE";
    private static final String EXTRA_REPETE = "EXTRA_REPETE";
    private static final String TVA_INHABITUELLE = "TVA_INHABITUELLE";
    private static final String MONTANT_EXTRAS = "extraAmount";
    private static final String PERCEMENT = "Percement";

    private UUID d1() {
        return controles.decompte(c, 1, "4", "0");
    }

    private UUID d2() {
        return controles.decompte(c, 2, "2", "4");
    }

    private void montants(UUID decompte, String... colonneValeur) {
        controles.nombres(TABLE_DECOMPTE, decompte, colonneValeur);
    }

    // ------------------------------------------------------------------ quantités et prix

    /** Marché de 10 : seule la part de ce décompte compte, même si le marché était déjà dépassé. */
    @ParameterizedTest
    @CsvSource({"4, 8, 2000", "11, 1, 1000"})
    void depassementMarche_impactLimiteAuDecompte(String quantiteD1, String quantiteD2, String impactHT) throws Exception {
        controles.decompte(c, 1, quantiteD1, "0");
        UUID d2 = controles.decompte(c, 2, quantiteD2, quantiteD1);

        Reponse r = seulCode(d2, DEPASSEMENT_MARCHE, A_VERIFIER);

        assertThat(r.nombre("$.anomalies[0].impactHT")).isEqualByComparingTo(impactHT);
    }

    @Test
    void depassementMarche_cumulEgalAuMarche_rien() throws Exception {
        d1();
        aucuneAnomalie(controles.decompte(c, 2, "6", "4"));
    }

    @Test
    void depassementMarche_ligneAZeroIgnoree() throws Exception {
        controles.decompte(c, 1, "11", "0");
        UUID d2 = controles.sansLigne(c, 2, "2");
        controles.ligne(c, d2, "0", "11");
        surSecondeLigne(d2, "2");

        aucuneAnomalie(d2);
    }

    @Test
    void quantiteNegative_correctionDUnDecomptePrecedent() throws Exception {
        d1();
        UUID d2 = controles.sansLigne(c, 2, "2");
        controles.ligne(c, d2, "-1", "4");
        surSecondeLigne(d2, "3");

        seulCode(d2, "QUANTITE_NEGATIVE", A_VERIFIER);
    }

    private void surSecondeLigne(UUID decompte, String quantite) {
        decomptes.ligne(decompte, controles.ligneBordereau(c.lot(), 2), 2, quantite, "0", PRIX, TVA);
    }

    @ParameterizedTest
    @CsvSource({"UnitPriceHT, 1100", "VatRatio, 0.1", "FODECRatio, 0.05"})
    void prixDifferent_duBordereau(String colonne, String valeur) throws Exception {
        UUID d = d1();
        controles.nombres(TABLE_BORDEREAU, c.bordereau(), colonne, valeur);

        seulCode(d, "PRIX_DIFFERENT", A_VERIFIER);
    }

    // ------------------------------------------------------------------ retenues

    @Test
    void rgCumulee_nonRetenueAuDernierDecompte() throws Exception {
        UUID d = d1();
        montants(d, TAUX_RG, "0", "WarrantyAmount", "0", NET, "4800");

        seulCode(d, RG_CUMULEE, A_VERIFIER);
    }

    /** RG de D1 oubliée puis rattrapée par D2 : 10 % × 7200 = 720. */
    @Test
    void rgCumulee_rattrapeeAuDecompteSuivant_rien() throws Exception {
        UUID d1 = d1();
        UUID d2 = d2();
        montants(d1, TAUX_RG, "0", "WarrantyAmount", "0", NET, "4800");
        montants(d2, "WarrantyAmount", "720", NET, "1680");

        aucuneAnomalie(d1, d2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"WarrantyBasedOnAmount", "AdvanceBasedOnAmount", "ProrataBasedOnAmount", "DECBasedOnAmount",
            "TRCBasedOnAmount"})
    void retenueManuelle_baseeSurLeMontant(String indicateur) throws Exception {
        UUID d = d1();
        decomptes.poser(TABLE_DECOMPTE, d, indicateur, true);

        seulCode(d, "RETENUE_MANUELLE", A_VERIFIER);
    }

    // ------------------------------------------------------------------ net et facture

    @Test
    void netNegatif() throws Exception {
        UUID d = d1();
        montants(d, "WorkingOutAdvanceAmount", "5000", NET, "-680");

        seulCode(d, "NET_NEGATIF", A_VERIFIER);
    }

    @Test
    void netSansDetail_porteParLesFluctuations() throws Exception {
        UUID d = controles.sansLigne(c, 1, "0");
        montants(d, "Fluctuations", PRIX, "FluctuationsToPay", PRIX, NET, PRIX);

        seulCode(d, "NET_SANS_DETAIL", A_VERIFIER);
    }

    @Test
    void decompteVide() throws Exception {
        seulCode(controles.sansLigne(c, 1, "0"), "DECOMPTE_VIDE", A_VERIFIER);
    }

    @ParameterizedTest
    @CsvSource({"1.5, 4321.5, true", "-1.5, 4318.5, true", "0.5, 4320.5, false"})
    void regularisation_deplusDUnDirham(String regularisation, String netFacture, boolean signalee) throws Exception {
        UUID d = d1();
        controles.nombres(TABLE_FACTURE, controles.facture(c, d, netFacture), "AmountRegul", regularisation);

        codeOuRien(d, signalee, "REGULARISATION", A_VERIFIER);
    }

    @Test
    void nonFacture_alorsQueLeSuivantLEst() throws Exception {
        UUID d1 = d1();
        UUID d2 = d2();
        aucuneAnomalie(d1);

        controles.facture(c, d2, "2160");

        seulCode(d1, "NON_FACTURE", A_VERIFIER);
        aucuneAnomalie(d2);
    }

    // ------------------------------------------------------------------ TVA et extras

    @Test
    void tvaInhabituelle_surUneLigne() throws Exception {
        UUID d = controles.sansLigne(c, 1, "4");
        controles.nombres(TABLE_BORDEREAU, c.bordereau(), "VatRatio", "0.1");
        decomptes.ligne(d, c.bordereau(), 1, "4", "0", PRIX, "0.1");
        montants(d, "AmountVat", "400", "AmountTTC", "4400", "WarrantyAmount", "440", NET, "3960");

        seulCode(d, TVA_INHABITUELLE, A_VERIFIER);
    }

    @Test
    void tvaInhabituelle_surUnExtra() throws Exception {
        UUID d = d1();
        decomptes.extra(d, "1", "100", "0.1");
        montants(d, MONTANT_EXTRAS, "110", NET, "4430");

        seulCode(d, TVA_INHABITUELLE, A_VERIFIER);
    }

    @ParameterizedTest
    @CsvSource({"Percement, true", "Rebouchage, false"})
    void extraRepete_dansLeMemeDecompte_seulLePlusTardif(String second, boolean signale) throws Exception {
        UUID d = d1();
        extras.extra(d, 1, PERCEMENT);
        extras.extra(d, 2, second);
        montants(d, MONTANT_EXTRAS, "240", NET, "4560");

        codeOuRien(d, signale, EXTRA_REPETE, A_VERIFIER);
        assertThat(fiche(d).ids(CODES_ANOMALIES)).hasSize(signale ? 1 : 0);
    }

    @Test
    void extraRepete_dUnDecomptePrecedent_signaleLeSecondSeul() throws Exception {
        UUID d1 = d1();
        UUID d2 = d2();
        extras.extra(d1, 1, PERCEMENT);
        extras.extra(d2, 1, PERCEMENT);
        montants(d1, MONTANT_EXTRAS, "120", NET, "4440");
        montants(d2, MONTANT_EXTRAS, "120", NET, "2280");

        aucuneAnomalie(d1);
        seulCode(d2, EXTRA_REPETE, A_VERIFIER);
    }
}
