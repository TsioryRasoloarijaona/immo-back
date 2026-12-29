package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.config.EcrituresValidees;
import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.controller.projet.SocleControlesDecompte.CODES_ANOMALIES;
import static com.tsix.immocrm.controller.projet.SocleControlesDecompte.CONTROLES;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_MODIFIER;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_RECALCULER;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FEATURE-mcp-decomptes.md D : {@code ?action=} simule recalcul, cumuls et dernier comme l'action réelle, sans rien écrire. */
class SimulationActionsDecompteTest extends SocleSimulationDecompte {

    private static final String RECALCUL = "RECALCUL";
    private static final String ANTERIEURE = "QUANTITE_ANTERIEURE";
    /** Ce que ces actions changent ; les identifiants des lignes rechargées sont tirés au sort. */
    private static final List<String> CHAMPS = List.of("netAPayer", "montantHT", "montantTTC", "tauxRetenueGarantie",
            "retenueGarantie", "dernier", "lignes[*].ligneMarcheId", "lignes[*].quantiteSaisie", "lignes[*].quantiteAnterieure",
            "lignes[*].quantitePeriode", "lignes[*].prixUnitaireHT");

    @Autowired private ApplicationEvents evenements;

    private RequestPostProcessor tousDroits() {
        return connecte(compte(DROIT_MODIFIER, DROIT_RECALCULER), "Commercial");
    }

    private Reponse simulerAction(String action, RequestPostProcessor qui) throws Exception {
        return envoyer(post(DECOMPTES + "/" + d2 + SIMULATION).param("action", action).with(qui), VIDE);
    }

    /** Taux de RG propre au décompte et cumul antérieur faux : chacune des trois actions a quelque chose à changer. */
    private void ecarterDuLot() throws Exception {
        assertThat(enregistrer(d2, "{\"tauxRetenueGarantie\":5}", modificateur).statut()).isEqualTo(200);
        validerSansRetour(() -> decomptes.poser("PrjWorkingOutLine", ligne2, "QuantityOld", BigDecimal.valueOf(3)));
    }

    @ParameterizedTest
    @CsvSource({"RECALCUL,recalcul", "CUMULS,cumuls", "DERNIER,dernier"})
    void action_memeResultatQueLaVraie_etRienEcrit(String action, String route) throws Exception {
        RequestPostProcessor qui = tousDroits();
        ecarterDuLot();
        Map<String, String> avant = photo();
        evenements.clear();

        Reponse simulation = simulerAction(action, qui);

        assertThat(simulation.statut()).as(simulation.corps()).isEqualTo(200);
        assertThat(photo()).isEqualTo(avant);
        assertThat(evenements.stream(EcrituresValidees.class)).isEmpty();
        Reponse reelle = envoyer(post(DECOMPTES + "/" + d2 + "/" + route).with(qui), "");
        assertThat(reelle.statut()).as(reelle.corps()).isEqualTo(200);
        for (String champ : CHAMPS) {
            assertThat(simulation.valeur("$.apres." + champ)).as(champ).isEqualTo(reelle.valeur("$." + champ));
        }
        assertThat(simulation.ids(CODES_ANOMALIES)).isEqualTo(lire(CONTROLES).ids(CODES_ANOMALIES));
    }

    /** L'antérieur faux est signalé avant ; recharger les cumuls le corrige, et le décompte réel reste signalé. */
    @Test
    void anomaliesAvant_etatActuel_anomalies_etatDApres() throws Exception {
        ecarterDuLot();

        Reponse r = simulerAction("CUMULS", tousDroits());

        assertThat(r.ids("$.anomaliesAvant[*].code")).contains(ANTERIEURE).isEqualTo(lire(CONTROLES).ids(CODES_ANOMALIES));
        assertThat(r.ids(CODES_ANOMALIES)).doesNotContain(ANTERIEURE);
    }

    /** Quantité 0,3333333 arrondie à 6 décimales par la base : à 500 000 DH l'unité, l'écart dépasse la tolérance. */
    @Test
    void anomalies_luesApresArrondiDeLaBase_commeLesVraisControles() throws Exception {
        validerSansRetour(() -> decomptes.poser("PrjWorkingOutLine", ligne2, "UnitPriceHT", BigDecimal.valueOf(500_000)));
        String corps = "{\"lignes\":[{\"id\":\"" + ligne2 + "\",\"avancement\":43.333333}]}";

        Reponse r = simuler(d2, corps, modificateur);
        assertThat(enregistrer(d2, corps, modificateur).statut()).isEqualTo(200);

        assertThat(r.ids(CODES_ANOMALIES)).contains("MONTANT").isEqualTo(lire(CONTROLES).ids(CODES_ANOMALIES));
    }

    /** Marché de 10, 4 antérieurs, 2 saisis : l'action porte la ligne aux 6 restants. */
    @Test
    void dernier_porteLesQuantitesAuTotalDuMarche() throws Exception {
        Reponse r = simulerAction("DERNIER", tousDroits());

        assertThat(r.nombre("$.avant.lignes[0].quantiteSaisie")).isEqualByComparingTo("2");
        assertThat(r.nombre("$.apres.lignes[0].quantiteSaisie")).isEqualByComparingTo("6");
        assertThat(r.valeur("$.avant.dernier")).isEqualTo(false);
        assertThat(r.valeur("$.apres.dernier")).isEqualTo(true);
    }

    @Test
    void recalcul_reprendLeTauxDuLot() throws Exception {
        ecarterDuLot();

        Reponse r = simulerAction(RECALCUL, tousDroits());

        assertThat(r.nombre("$.avant.tauxRetenueGarantie")).isEqualByComparingTo("5");
        assertThat(r.nombre("$.apres.tauxRetenueGarantie")).isEqualByComparingTo("10");
    }

    @Test
    void recalcul_sansLeDroitDeRecalculer_403() throws Exception {
        assertThat(simulerAction(RECALCUL, modificateur).statut()).isEqualTo(403);
    }

    @Test
    void actionInconnue_400() throws Exception {
        assertThat(simulerAction("SUPPRIMER", tousDroits()).statut()).isEqualTo(400);
    }
}
