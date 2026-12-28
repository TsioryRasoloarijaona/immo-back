package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.FOURNISSEUR;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.NET;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_DECOMPTE;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_FACTURE;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_LIGNE;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_LOT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Règles ERREUR de FEATURE-mcp-decomptes.md (lot A) : une seule valeur fausse, exactement son code. */
class ControlesDecompteErreursTest extends SocleControlesDecompte {

    private static final String QUANTITE_ANTERIEURE = "QUANTITE_ANTERIEURE";
    private static final String QUANTITE_PERIODE = "QUANTITE_PERIODE";
    private static final String MONTANT = "MONTANT";
    private static final String LIGNE_BORDEREAU = "LIGNE_BORDEREAU";
    private static final String ORDRE = "ORDRE";
    private static final String FACTURE_DIFFERENTE = "FACTURE_DIFFERENTE";
    private static final String TROP_REGLE = "TROP_REGLE";
    private static final String DATE = "DocDate";
    private static final String NET_D1 = "4320";
    private static final BigDecimal PRECISION = new BigDecimal("0.0001");

    @Autowired private FixtureProjetLots lots;

    private UUID d1() {
        return controles.decompte(c, 1, "4", "0");
    }

    private UUID d2() {
        return controles.decompte(c, 2, "2", "4");
    }

    private static Timestamp jour(int mois, int jour) {
        return Timestamp.valueOf(LocalDateTime.of(2026, mois, jour, 0, 0));
    }

    private static void presque(Reponse r, String champ, String attendu) {
        assertThat(r.nombre("$.anomalies[0]." + champ).abs()).as(champ)
                .isCloseTo(new BigDecimal(attendu), within(PRECISION));
    }

    // ------------------------------------------------------------------ socle juste et contrat de la fiche

    @Test
    void decomptesJustes_aucuneAnomalie_etIdentiteDuDecompte() throws Exception {
        UUID d1 = d1();
        UUID d2 = d2();

        aucuneAnomalie(d1, d2);
        Reponse r = fiche(d2);
        assertThat(r.valeur("$.decompteId")).isEqualTo(d2.toString());
        assertThat(r.valeur("$.code")).isEqualTo("DC2-" + c.jeton());
        assertThat(r.valeur("$.lotCode")).isEqualTo("LCD-" + c.jeton());
        assertThat(r.valeur("$.projetCode")).asString().startsWith("PCD-");
        assertThat(r.valeur("$.fournisseurNom")).asString().contains("FCD-" + c.jeton());
        assertThat(r.valeur("$.verrouille")).isEqualTo(false);
        assertThat(fiche(d1).valeur("$.verrouille")).isEqualTo(true);
    }

    /** Extras et retenue forfaitaire entrent dans le recalcul : 120 TTC d'extra, 50 de retenue. */
    @Test
    void decompteJuste_avecExtraEtRetenueForfaitaire_aucuneAnomalie() throws Exception {
        UUID d = d1();
        extras.extra(d, 1, "Percement");
        extras.retenue(d, 1, "Nettoyage", "50");
        controles.nombres(TABLE_DECOMPTE, d, "extraAmount", "120", "nonRefundableRetainer", "50", NET, "4390");

        aucuneAnomalie(d);
    }

    // ------------------------------------------------------------------ quantités

    @ParameterizedTest
    @CsvSource({"3, true", "4.002, true", "4.0005, false"})
    void quantiteAnterieure_compareeAuxDecomptesPrecedents(String anterieure, boolean signalee) throws Exception {
        UUID d1 = d1();
        UUID d2 = controles.decompte(c, 2, "2", anterieure);

        codeOuRien(d2, signalee, QUANTITE_ANTERIEURE, ERREUR);
        aucuneAnomalie(d1);
    }

    @Test
    void anomalieDeLigne_porteLaLigneEtLesValeurs() throws Exception {
        d1();
        UUID d2 = controles.sansLigne(c, 2, "2");
        UUID ligne = controles.ligne(c, d2, "2", "3");

        Reponse r = seulCode(d2, QUANTITE_ANTERIEURE, ERREUR);

        assertThat(r.valeur("$.anomalies[0].ligneId")).isEqualTo(ligne.toString());
        assertThat(r.valeur("$.anomalies[0].ligneDesignation")).isEqualTo("Ligne 1");
        presque(r, "attendu", "4");
        presque(r, "enregistre", "3");
        presque(r, "ecart", "1");
        assertThat(r.valeur("$.anomalies[0].impactHT")).isNull();
    }

    @Test
    void quantitePeriode_differenteDeLaQuantiteSaisie() throws Exception {
        UUID d = controles.sansLigne(c, 1, "4");
        controles.nombres(TABLE_LIGNE, controles.ligne(c, d, "4", "0"), "QuantityOrigin", "5");

        seulCode(d, QUANTITE_PERIODE, ERREUR);
    }

    /** Coefficient 0,8, antérieure 4, période 2 : saisie juste = 3,5 en cumul, 2,5 en quantité exécutée. */
    @ParameterizedTest
    @CsvSource({"false, 3.5, false", "true, 2.5, false", "true, 3.5, true", "false, 2.5, true"})
    void quantitePeriode_suitLeCoefficientEtLeModeDuLot(boolean quantiteExecutee, String saisie, boolean signalee)
            throws Exception {
        d1();
        decomptes.poser(TABLE_LOT, c.lot(), "ExecutedQuantityBasedInsert", quantiteExecutee);
        UUID d2 = controles.sansLigne(c, 2, "2");
        controles.nombres(TABLE_LIGNE, controles.ligne(c, d2, "2", "4"), "QuantityOrigin", saisie, "Coefficient", "0.8");

        codeOuRien(d2, signalee, QUANTITE_PERIODE, ERREUR);
    }

    // ------------------------------------------------------------------ montants

    @ParameterizedTest
    @ValueSource(strings = {"AmountHT", "AmountVat", "AmountTTC", "extraAmount", "StockAmountToPay", "FluctuationsToPay",
            "WarrantyAmount", "AdvanceAmount", "proportionAmount", "insuranceDECAmount", "insuranceTRCAmount",
            "nonRefundableRetainer", NET})
    void montant_toleranceCinqCentimes_uneAnomalieParMontant(String colonne) throws Exception {
        UUID d = d1();
        controles.decaler(d, colonne, "0.04");
        aucuneAnomalie(d);

        controles.decaler(d, colonne, "0.02");
        Reponse r = seulCode(d, MONTANT, ERREUR);

        assertThat(r.ids(CODES_ANOMALIES)).hasSize(1);
        presque(r, "ecart", "0.06");
    }

    @Test
    void montant_deuxMontantsFaux_deuxAnomalies() throws Exception {
        UUID d = d1();
        controles.decaler(d, "AmountVat", "1");
        controles.decaler(d, NET, "1");

        assertThat(seulCode(d, MONTANT, ERREUR).ids(CODES_ANOMALIES)).hasSize(2);
    }

    // ------------------------------------------------------------------ bordereau

    @Test
    void ligneBordereau_dUnAutreLot() throws Exception {
        UUID d = controles.sansLigne(c, 1, "4");
        controles.ligne(controles.autreLot(c), d, "4", "0");

        seulCode(d, LIGNE_BORDEREAU, ERREUR);
    }

    @Test
    void ligneBordereau_deuxFoisDansLeDecompte() throws Exception {
        UUID d = controles.sansLigne(c, 1, "4");
        controles.ligne(c, d, "2", "0");
        controles.ligne(c, d, "2", "0");

        seulCode(d, LIGNE_BORDEREAU, ERREUR);
    }

    @Test
    void ligneBordereau_ligneLibreAdmise() throws Exception {
        UUID d = controles.sansLigne(c, 1, "4");
        controles.detacherDuBordereau(controles.ligne(c, d, "4", "0"));

        aucuneAnomalie(d);
    }

    // ------------------------------------------------------------------ ordre

    @Test
    void ordre_trou_signaleCeluiSansPredecesseur() throws Exception {
        UUID d1 = d1();
        UUID d3 = controles.decompte(c, 3, "2", "4");

        seulCode(d3, ORDRE, ERREUR);
        aucuneAnomalie(d1);
    }

    @Test
    void ordre_lePremierDoitPorterLeNumeroUn() throws Exception {
        seulCode(controles.decompte(c, 2, "2", "0"), ORDRE, ERREUR);
    }

    @Test
    void ordre_numeroEnDouble_signaleLesDeux() throws Exception {
        UUID premier = d1();
        UUID second = controles.decompte(c, 2, "2", "0");
        decomptes.poser(TABLE_DECOMPTE, second, "Sorting", 1);

        seulCode(premier, ORDRE, ERREUR);
        seulCode(second, ORDRE, ERREUR);
    }

    @Test
    void ordre_dateAvantLeDecomptePrecedent_signaleCeluiTropTot() throws Exception {
        UUID d1 = d1();
        UUID d2 = d2();
        decomptes.poser(TABLE_DECOMPTE, d2, DATE, jour(2, 15));

        seulCode(d2, ORDRE, ERREUR);
        aucuneAnomalie(d1);
    }

    /** D1 du 1er mars avant l'ordre de service du 2 ; D2 du 2 mars est à égalité, donc admis. */
    @Test
    void ordre_dateAvantLOrdreDeService() throws Exception {
        UUID d1 = d1();
        UUID d2 = d2();
        decomptes.poser(TABLE_LOT, c.lot(), "ServiceOrderDate", jour(3, 2));

        seulCode(d1, ORDRE, ERREUR);
        aucuneAnomalie(d2);
    }

    @Test
    void ordre_decompteFinalSuiviDUnAutre_signaleLeFinal() throws Exception {
        UUID d1 = d1();
        decomptes.poser(TABLE_DECOMPTE, d1, "FinalWorkingOut", true);
        aucuneAnomalie(d1);

        UUID d2 = d2();

        seulCode(d1, ORDRE, ERREUR);
        aucuneAnomalie(d2);
    }

    // ------------------------------------------------------------------ facture et règlements

    @ParameterizedTest
    @CsvSource({"4320, false", "4320.04, false", "4320.06, true"})
    void factureDifferente_netToleranceCinqCentimes(String netFacture, boolean signalee) throws Exception {
        UUID d = d1();
        controles.facture(c, d, netFacture);

        codeOuRien(d, signalee, FACTURE_DIFFERENTE, ERREUR);
    }

    @Test
    void factureDifferente_autreFournisseur() throws Exception {
        UUID d = d1();
        UUID facture = controles.facture(c, d, NET_D1);
        decomptes.poser(TABLE_FACTURE, facture, FOURNISSEUR, lots.fournisseur("AUTRE-" + c.jeton()).toString());

        seulCode(d, FACTURE_DIFFERENTE, ERREUR);
    }

    /** Le spec ne dit pas lequel des deux porte l'anomalie : au moins un, et aucun autre code. */
    @Test
    void factureDifferente_uneFacturePourDeuxDecomptes() throws Exception {
        UUID d1 = controles.decompte(c, 1, "2", "0");
        UUID d2 = controles.decompte(c, 2, "2", "2");
        UUID facture = controles.facture(c, d1, "2160");
        decomptes.poser(TABLE_DECOMPTE, d2, "BuyDocumentId", facture.toString());

        List<String> codes = new ArrayList<>(fiche(d1).ids(CODES_ANOMALIES));
        codes.addAll(fiche(d2).ids(CODES_ANOMALIES));

        assertThat(codes).isNotEmpty().containsOnly(FACTURE_DIFFERENTE);
    }

    @ParameterizedTest
    @CsvSource({"4320.04, false", "4320.06, true"})
    void tropRegle_toleranceCinqCentimes(String regle, boolean signale) throws Exception {
        UUID d = d1();
        controles.reglement(controles.facture(c, d, NET_D1), regle, "POINTED");

        codeOuRien(d, signale, TROP_REGLE, ERREUR);
    }

    @Test
    void tropRegle_reglementAnnuleIgnore() throws Exception {
        UUID d = d1();
        UUID facture = controles.facture(c, d, NET_D1);
        controles.reglement(facture, NET_D1, "POINTED");
        controles.reglement(facture, "1000", "CANCELED");

        aucuneAnomalie(d);
    }
}
