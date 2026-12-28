package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureControlesDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureDossierVente;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.NET;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_BORDEREAU;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_DECOMPTE;
import static org.assertj.core.api.Assertions.assertThat;

/** Corrections de la revue 1 des contrôles des décomptes (FEATURE-mcp-decomptes.md, lot A). */
class ControlesDecompteRevueTest extends SocleControlesDecompte {

    private static final String LISTE = DECOMPTES + CONTROLES;
    private static final String IDS = "$.page.content[*].decompteId";
    private static final String PRIX_DIFFERENT = "PRIX_DIFFERENT";

    @Autowired private FixtureProjetLots lots;

    private UUID d1() {
        return controles.decompte(c, 1, "4", "0");
    }

    @Test
    void tropRegle_factureNegativeNonReglee_jamaisTropReglee() throws Exception {
        UUID d = d1();
        controles.facture(c, d, "-1080");

        assertThat(fiche(d).ids(CODES_ANOMALIES)).isNotEmpty().doesNotContain("TROP_REGLE");
    }

    /** La ligne vise le bordereau d'un autre lot (quantité 1, prix 1234) : LIGNE_BORDEREAU seule, rien de cet autre lot. */
    @Test
    void ligneDUnAutreLot_niDepassementNiPrix_aucuneValeurDeLAutreLot() throws Exception {
        Chantier autre = controles.autreLot(c);
        controles.nombres(TABLE_BORDEREAU, autre.bordereau(), "Quantity", "1", "UnitPriceHT", "1234");
        UUID d = controles.sansLigne(c, 1, "4");
        controles.ligne(autre, d, "4", "0");

        Reponse r = seulCode(d, "LIGNE_BORDEREAU", ERREUR);

        assertThat(r.corps()).doesNotContain("1234");
    }

    @ParameterizedTest
    @CsvSource({"6.0009, false", "6.0011, true"})
    void depassementMarche_toleranceMillieme(String quantite, boolean signale) throws Exception {
        d1();

        codeOuRien(controles.decompte(c, 2, quantite, "4"), signale, "DEPASSEMENT_MARCHE", A_VERIFIER);
    }

    @ParameterizedTest
    @CsvSource({
            "UnitPriceHT, 1000.004, false", "UnitPriceHT, 1000.006, true",
            "VatRatio, 0.200009, false", "VatRatio, 0.200011, true",
            "FODECRatio, 0.000009, false", "FODECRatio, 0.000011, true"})
    void prixDifferent_tolerances(String colonne, String valeur, boolean signale) throws Exception {
        UUID d = d1();
        controles.nombres(TABLE_BORDEREAU, c.bordereau(), colonne, valeur);

        codeOuRien(d, signale, PRIX_DIFFERENT, A_VERIFIER);
    }

    @ParameterizedTest
    @CsvSource({"Percement, '  pERCEMENT ', true", "'', '', false", "'  ', '  ', false"})
    void extraRepete_sansCasseNiBlancs_sansDesignationJamais(String premier, String second, boolean signale)
            throws Exception {
        UUID d = d1();
        extras.extra(d, 1, premier);
        extras.extra(d, 2, second);
        controles.nombres(TABLE_DECOMPTE, d, "extraAmount", "240", NET, "4560");

        codeOuRien(d, signale, "EXTRA_REPETE", A_VERIFIER);
    }

    @Test
    void perimetreVide_pageVide() throws Exception {
        d1();
        RequestPostProcessor sansProjet = FixtureDossierVente.connecte(lots.compte("mcv." + c.jeton()), "Commercial");

        Reponse r = appeler(sansProjet, LISTE);

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        assertThat(r.valeur("$.controles")).isEqualTo(0);
        assertThat(r.ids(IDS)).isEmpty();
    }

    @Test
    void compteHabiliteSurASeul_neVoitJamaisB() throws Exception {
        UUID surA = d1();
        decomptes.poser(TABLE_DECOMPTE, surA, "WarrantyBasedOnAmount", true);
        Chantier b = controles.chantier();
        UUID surB = controles.decompte(b, 1, "4", "0");
        decomptes.poser(TABLE_DECOMPTE, surB, "WarrantyBasedOnAmount", true);

        Reponse tout = appeler(c.lecteur(), LISTE, "size", "1000");
        Reponse filtreB = appeler(c.lecteur(), LISTE, "projetIds", b.projet().toString());

        assertThat(tout.ids(IDS)).contains(surA.toString()).doesNotContain(surB.toString());
        assertThat(filtreB.ids(IDS)).isEmpty();
        assertThat(filtreB.valeur("$.controles")).isEqualTo(0);
        assertThat(fiche(surA).statut()).isEqualTo(200);
        assertThat(appeler(c.lecteur(), DECOMPTES + "/" + surB + CONTROLES).statut()).isEqualTo(404);
    }
}
