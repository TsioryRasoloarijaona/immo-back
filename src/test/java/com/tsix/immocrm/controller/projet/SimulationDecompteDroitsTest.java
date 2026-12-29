package com.tsix.immocrm.controller.projet;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureCleApi;
import com.tsix.immocrm.security.ApiKeyAuthenticationFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_MODIFIER;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_RECALCULER;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_SUPPRIMER;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FEATURE-mcp-decomptes.md D : la simulation refuse comme le PUT du même corps, et la portée de clé qui l'ouvre. */
class SimulationDecompteDroitsTest extends SocleSimulationDecompte {

    private static final String COMMERCIAL = "Commercial";
    private static final String LIRE = "DECOMPTES_LIRE";
    private static final String ECRIRE = "DECOMPTES_ECRIRE";
    private static final String HORS_PORTEE = ApiKeyAuthenticationFilter.CODE_HORS_PORTEE;

    @Autowired private FixtureCleApi cles;

    /** Même statut et même message que le PUT, qui sert de témoin ; rien n'est écrit. */
    private void refuseCommeLePut(UUID decompte, String corps, RequestPostProcessor qui, int statut) throws Exception {
        Map<String, String> avant = photo();

        Reponse put = enregistrer(decompte, corps, qui);
        Reponse r = simuler(decompte, corps, qui);

        assertThat(put.statut()).as("témoin PUT : " + put.corps()).isEqualTo(statut);
        assertThat(r.statut()).as(r.corps()).isEqualTo(statut);
        assertThat(detail(r)).isEqualTo(detail(put));
        assertThat(photo()).isEqualTo(avant);
    }

    /** Corps vide pour une date illisible (400 de Spring) et pour une route absente. */
    private static Object detail(Reponse r) {
        if (r.corps().isEmpty()) {
            return "";
        }
        Map<String, Object> probleme = JsonPath.read(r.corps(), "$");
        return probleme.get("detail");
    }

    private Reponse parCle(AdmUser compte, String portee) throws Exception {
        String cle = valider(() -> cles.cle(compte, portee));
        return envoyer(post(DECOMPTES + "/" + d2 + SIMULATION).header(ApiKeyAuthenticationFilter.EN_TETE, cle), VIDE);
    }

    // ------------------------------------------------------------------ refus de l'enregistrement

    @Test
    void refus404_idInconnu() throws Exception {
        UUID inconnu = UUID.randomUUID();

        refuseCommeLePut(inconnu, VIDE, modificateur, 404);

        assertThat(simuler(inconnu, VIDE, modificateur).corps()).as("404 métier, pas route absente").contains("detail");
    }

    @Test
    void refus404_horsPerimetre() throws Exception {
        RequestPostProcessor etranger = connecte(compteAutreProjet(), COMMERCIAL);

        refuseCommeLePut(d2, VIDE, etranger, 404);

        assertThat(simuler(d2, VIDE, etranger).corps()).as("404 métier, pas route absente").contains("detail");
    }

    @Test
    void refus403_sansDroitModifier() throws Exception {
        RequestPostProcessor sansDroit = connecte(compte(DROIT_RECALCULER, DROIT_SUPPRIMER), COMMERCIAL);

        refuseCommeLePut(d2, VIDE, sansDroit, 403);

        assertThat(simuler(d2, VIDE, sansDroit).statut()).isEqualTo(403);
    }

    @Test
    void refus409_facture() throws Exception {
        valider(() -> controles.facture(c, d2, "2160"));

        refuseCommeLePut(d2, VIDE, modificateur, 409);

        assertThat(simuler(d2, VIDE, modificateur).statut()).isEqualTo(409);
    }

    @Test
    void refus409_pasLeDernierDuLot() throws Exception {
        refuseCommeLePut(d1, VIDE, modificateur, 409);

        assertThat(simuler(d1, VIDE, modificateur).statut()).isEqualTo(409);
    }

    /** Antérieure au décompte 1 (01/03/2026), puis illisible. */
    @ParameterizedTest
    @ValueSource(strings = {"2026-02-15", "pas-une-date"})
    void refus400_dateInvalide(String date) throws Exception {
        String corps = "{\"dateDocument\":\"" + date + "\"}";

        refuseCommeLePut(d2, corps, modificateur, 400);

        assertThat(simuler(d2, corps, modificateur).statut()).isEqualTo(400);
    }

    // ------------------------------------------------------------------ clé d'API

    @Test
    void cle_porteeEcrire_200() throws Exception {
        Map<String, String> avant = photo();

        Reponse r = parCle(compte(DROIT_MODIFIER), ECRIRE);

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        assertThat(r.valeur("$.apres.id")).isEqualTo(d2.toString());
        assertThat(photo()).isEqualTo(avant);
    }

    @Test
    void cle_porteeLireSeule_403HorsPortee() throws Exception {
        Reponse r = parCle(compte(DROIT_MODIFIER), LIRE);

        assertThat(r.statut()).as(r.corps()).isEqualTo(403);
        assertThat(r.corps()).contains(HORS_PORTEE);
    }

    /** La portée n'ajoute aucun droit OMRAN au compte de la clé. */
    @Test
    void cle_porteeEcrire_compteSansDroitModifier_403SansCodeHorsPortee() throws Exception {
        Reponse r = parCle(compte(DROIT_RECALCULER), ECRIRE);

        assertThat(r.statut()).as(r.corps()).isEqualTo(403);
        assertThat(r.corps()).doesNotContain(HORS_PORTEE);
    }
}
