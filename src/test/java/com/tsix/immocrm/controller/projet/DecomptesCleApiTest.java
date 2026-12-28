package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureCleApi;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureDossierVente;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import com.tsix.immocrm.security.ApiKeyAuthenticationFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_MODIFIER;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_RECALCULER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * FEATURE-mcp-decomptes.md B : portées {@code DECOMPTES_LIRE} et {@code DECOMPTES_ECRIRE} en HTTP. Dans les chemins,
 * {@code {d}} et {@code {l}} désignent le décompte et le lot du chantier. Motifs seuls : {@link DecomptesCleApiRoutesTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DecomptesCleApiTest {

    private static final String LIRE = "DECOMPTES_LIRE";
    private static final String ECRIRE = "DECOMPTES_ECRIRE";
    private static final String[] TOUTES_SAUF_LIRE = {"PRE_PROSPECTIONS_ECRIRE", "PRE_PROSPECTIONS_LIRE",
            "REFERENTIELS_LIRE", ECRIRE};
    private static final String ADMINISTRATEUR = "Administrateur";
    private static final String HORS_PORTEE = ApiKeyAuthenticationFilter.CODE_HORS_PORTEE;
    private static final String FICHE = "/decomptes/{d}";
    private static final String CREATION = "/lots/{l}/decomptes";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDossierVente vente;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureImpressionsDecompte impressions;
    @Autowired private FixtureCleApi cles;

    private Chantier c;
    /** Tous les droits OMRAN et projet habilité : un refus ne peut venir que de la portée. */
    private AdmUser admin;

    @BeforeEach
    void setUp() {
        c = impressions.chantier();
        admin = administrateur("prj.cle.");
        lots.habiliter(admin, c.projet());
    }

    /** Rôle exempté de la clause de statut des lots (celui du chantier n'en a pas) ; aucun projet habilité. */
    private AdmUser administrateur(String prefixe) {
        AdmUser compte = vente.compte(prefixe + c.jeton(), ADMINISTRATEUR);
        decomptes.flush();
        jdbc.update("UPDATE AdmRole SET WithSequenceFreeRestriction = 0 WHERE PKey IN "
                + "(SELECT AdmRoleId FROM AdmUserRole WHERE AdmUserId = ?)", compte.getId().toString());
        return compte;
    }

    private String chemin(String modele) {
        return "/api/projet" + modele.replace("{d}", c.decompte().toString()).replace("{l}", c.lot().toString());
    }

    /** Création : date ; Enregistrer : notes seules (champ absent = inchangé) ; autres : corps vide, ignoré. */
    private MockHttpServletRequestBuilder requete(String methode, String modele) {
        String corps = "{}";
        if (CREATION.equals(modele)) {
            corps = "{\"dateDocument\":\"2026-04-01\"}";
        } else if ("PUT".equals(methode) && FICHE.equals(modele)) {
            corps = "{\"notes\":\"Saisi par cle\"}";
        }
        MockHttpServletRequestBuilder r = request(HttpMethod.valueOf(methode), URI.create(chemin(modele)));
        return "GET".equals(methode) ? r : r.contentType(MediaType.APPLICATION_JSON).content(corps);
    }

    private ResultActions appeler(String cle, String methode, String modele) throws Exception {
        decomptes.flush();
        return mockMvc.perform(requete(methode, modele).header(ApiKeyAuthenticationFilter.EN_TETE, cle));
    }

    private void refuseHorsPortee(String cle, String methode, String modele) throws Exception {
        appeler(cle, methode, modele).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(HORS_PORTEE));
    }

    private static String corps(MockHttpServletResponse reponse) throws Exception {
        return reponse.getContentAsString(StandardCharsets.UTF_8);
    }

    private int nombreDecomptes() {
        decomptes.flush();
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM PrjWorkingOut WHERE PrjMarketId = ?", Integer.class,
                c.lot().toString());
        return n == null ? 0 : n;
    }

    private Map<String, Object> etat() {
        return decomptes.lire(c.decompte(), "FinalWorkingOut", "AmountTTC", "AmountToPay", "BuyDocumentId", "UserUpdate",
                "UserUpdateDateTime");
    }

    // ------------------------------------------------------------------ DECOMPTES_LIRE

    @ParameterizedTest
    @ValueSource(strings = {"/decomptes", "/decomptes/totaux", FICHE, "/decomptes/{d}/impressions",
            "/decomptes/{d}/impressions/fiche.pdf", "/lots", "/lots/{l}", "/lots/{l}/bordereau", "/lots/{l}/avances",
            "/lots/{l}/avenants", "/lots/{l}/avoirs", CREATION})
    void lire_ouvreLaLecture_200_etSansElle_403HorsPortee(String route) throws Exception {
        refuseHorsPortee(cles.cle(admin, TOUTES_SAUF_LIRE), "GET", route);

        appeler(cles.cle(admin, LIRE), "GET", route).andExpect(status().isOk());
    }

    /** Témoin des fixtures : les mêmes lectures passent en session. */
    @ParameterizedTest
    @ValueSource(strings = {"/decomptes", "/decomptes/totaux", FICHE, "/decomptes/{d}/impressions",
            "/decomptes/{d}/impressions/fiche.pdf", "/lots", "/lots/{l}", "/lots/{l}/bordereau", "/lots/{l}/avances",
            "/lots/{l}/avenants", "/lots/{l}/avoirs", CREATION})
    void temoin_lecturesEnSession_200(String route) throws Exception {
        decomptes.flush();

        mockMvc.perform(requete("GET", route).with(FixtureDossierVente.connecte(admin, ADMINISTRATEUR)))
                .andExpect(status().isOk());
    }

    /** Exclusions malgré {@code /*}, et lectures de lot non listées : fermées même avec toutes les portées. */
    @ParameterizedTest
    @ValueSource(strings = {"/decomptes/export", "/lots/export", "/lots/totaux", "/decomptes/{d}/lignes-rechargees",
            "/lots/{l}/bordereau/export", "/lots/{l}/bordereau-estimatif", "/lots/{l}/suivi", "/lots/{l}/transitions",
            "/lots/{l}/remboursements", "/lots/{l}/previsions", "/lots/{l}/demandes-achat", "/lots/{l}/impressions"})
    void lecturesExclues_toutesPortees_403HorsPortee(String route) throws Exception {
        refuseHorsPortee(cles.cleToutesPortees(admin), "GET", route);
    }

    // ------------------------------------------------------------------ DECOMPTES_ECRIRE

    /** Témoin des fixtures : les mêmes requêtes passent en session. */
    @ParameterizedTest
    @CsvSource({"POST, /lots/{l}/decomptes, 201", "PUT, /decomptes/{d}, 200", "POST, /decomptes/{d}/recalcul, 200",
            "POST, /decomptes/{d}/cumuls, 200", "POST, /decomptes/{d}/dernier, 200"})
    void temoin_ecrituresEnSession_2xx(String methode, String route, int attendu) throws Exception {
        decomptes.flush();

        mockMvc.perform(requete(methode, route).with(FixtureDossierVente.connecte(admin, ADMINISTRATEUR)))
                .andExpect(status().is(attendu));
    }

    @ParameterizedTest
    @CsvSource({"POST, /lots/{l}/decomptes, 201", "PUT, /decomptes/{d}, 200", "POST, /decomptes/{d}/recalcul, 200",
            "POST, /decomptes/{d}/cumuls, 200", "POST, /decomptes/{d}/dernier, 200"})
    void ecrire_ouvreLEcriture_etLireSeule_403HorsPortee(String methode, String route, int attendu) throws Exception {
        refuseHorsPortee(cles.cle(admin, LIRE), methode, route);

        appeler(cles.cle(admin, ECRIRE), methode, route).andExpect(status().is(attendu));
    }

    // ------------------------------------------------------------------ jamais ouvertes

    @ParameterizedTest
    @CsvSource({"DELETE, /decomptes/{d}", "POST, /decomptes/{d}/facture", "POST, /decomptes/{d}/avoir",
            "POST, /lots", "PATCH, /lots/{l}", "DELETE, /lots/{l}", "POST, /lots/{l}/transition", "POST, /lots/{l}/copie",
            "PUT, /lots/{l}/bordereau", "PUT, /lots/{l}/bordereau-estimatif", "POST, /lots/{l}/bordereau/import",
            "POST, /lots/{l}/avenants", "PUT, /lots/{l}/avenants/{d}", "DELETE, /lots/{l}/avenants/{d}",
            "DELETE, /lots/{l}/avoirs/{d}", "POST, /lots/{l}/pieces-a-payer", "POST, /lots/{l}/receptions",
            "PUT, /lots/{l}/echeances-rg", "POST, /lots/{l}/previsions/alignement"})
    void jamaisOuvertes_toutesPortees_403HorsPortee_rienEcrit(String methode, String route) throws Exception {
        Map<String, Object> avant = etat();

        refuseHorsPortee(cles.cleToutesPortees(admin), methode, route);

        assertThat(nombreDecomptes()).isEqualTo(1);
        assertThat(etat()).isEqualTo(avant);
    }

    // ------------------------------------------------------------------ chemins encodés ou étranges

    @ParameterizedTest
    @CsvSource({"POST, /decomptes/{d}/%66acture", "POST, /decomptes/{d}/avoi%72", "GET, /decomptes/expor%74",
            "GET, /lots/%65xport", "GET, /lots/tota%75x", "GET, /decomptes/{d}/lignes%2Drechargees",
            "GET, /decomptes/{d}/impressions/fiche", "GET, /decomptes/{d}/impressions/x/fiche.pdf",
            "GET, /lots/{l}/x/y", "GET, /lots/{l}/bordereau/%65xport"})
    void cheminEncodeOuProfond_toutesPortees_403HorsPortee(String methode, String route) throws Exception {
        refuseHorsPortee(cles.cleToutesPortees(admin), methode, route);
    }

    /** Le pare-feu de Spring Security répond 400 avant le filtre de clé ; à défaut, le filtre répond HORS_PORTEE. */
    @ParameterizedTest
    @CsvSource({"POST, /decomptes/{d}/facture;x", "POST, /decomptes/{d}/recalcul;x", "POST, /decomptes/{d}%2Ffacture",
            "POST, /decomptes/{d}/recalcul/../facture", "POST, /decomptes/{d}/recalcul%2F..%2Ffacture",
            "POST, /decomptes/{d}/%2E%2E/{d}/facture", "POST, /decomptes/{d}//facture",
            "POST, /decomptes/{d}/%2566acture", "GET, /decomptes/export;x", "GET, /lots/{l}/../export",
            "GET, /lots//export"})
    void cheminAmbigu_toutesPortees_refuse(String methode, String route) throws Exception {
        MockHttpServletResponse reponse = appeler(cles.cleToutesPortees(admin), methode, route).andReturn().getResponse();

        assertThat(reponse.getStatus()).isIn(400, 403);
        if (reponse.getStatus() == 403) {
            assertThat(corps(reponse)).contains(HORS_PORTEE);
        }
        assertThat(etat()).containsEntry("BuyDocumentId", null);
    }

    // ------------------------------------------------------------------ périmètre du compte de la clé

    @ParameterizedTest
    @ValueSource(strings = {"/decomptes", "/lots"})
    void perimetre_compteSansProjetHabilite_listeVide_habilite_nonVide(String liste) throws Exception {
        AdmUser compte = lots.compte("prj.cle.nu." + c.jeton());
        String cle = cles.cle(compte, LIRE);

        appeler(cle, "GET", liste).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        lots.habiliter(compte, c.projet());
        appeler(cle, "GET", liste).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {FICHE, "/lots/{l}"})
    void perimetre_compteSansProjetHabilite_fiche404_habilite_200(String fiche) throws Exception {
        AdmUser compte = lots.compte("prj.cle.nu." + c.jeton());
        String cle = cles.cle(compte, LIRE);

        MockHttpServletResponse refus = appeler(cle, "GET", fiche).andReturn().getResponse();

        assertThat(refus.getStatus()).isEqualTo(404);
        assertThat(corps(refus)).doesNotContain("No static resource");
        lots.habiliter(compte, c.projet());
        appeler(cle, "GET", fiche).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"POST, /lots/{l}/decomptes", "PUT, /decomptes/{d}", "POST, /decomptes/{d}/dernier"})
    void perimetre_ecritureSansProjetHabilite_404_rienEcrit(String methode, String route) throws Exception {
        AdmUser horsPerimetre = administrateur("prj.cle.hors.");
        Map<String, Object> avant = etat();

        MockHttpServletResponse refus = appeler(cles.cle(horsPerimetre, ECRIRE), methode, route).andReturn().getResponse();

        assertThat(refus.getStatus()).isEqualTo(404);
        assertThat(corps(refus)).doesNotContain("No static resource");
        assertThat(nombreDecomptes()).isEqualTo(1);
        assertThat(etat()).isEqualTo(avant);
    }

    // ------------------------------------------------------------------ droits OMRAN du compte de la clé

    @ParameterizedTest
    @CsvSource({"POST, /lots/{l}/decomptes", "PUT, /decomptes/{d}", "POST, /decomptes/{d}/recalcul",
            "POST, /decomptes/{d}/cumuls", "POST, /decomptes/{d}/dernier"})
    void droitOmranManquant_403SansCodeHorsPortee_rienEcrit_avecLeDroit_2xx(String methode, String route)
            throws Exception {
        AdmUser sansDroit = decomptes.utilisateur(c.projet(), c.jeton() + "S");
        AdmUser avecDroits = decomptes.utilisateur(c.projet(), c.jeton() + "A", DROIT_MODIFIER, DROIT_RECALCULER);
        Map<String, Object> avant = etat();

        MockHttpServletResponse refus = appeler(cles.cle(sansDroit, ECRIRE), methode, route).andReturn().getResponse();

        assertThat(refus.getStatus()).isEqualTo(403);
        assertThat(corps(refus)).doesNotContain(HORS_PORTEE);
        assertThat(nombreDecomptes()).isEqualTo(1);
        assertThat(etat()).isEqualTo(avant);
        appeler(cles.cle(avecDroits, ECRIRE), methode, route).andExpect(status().is2xxSuccessful());
    }

    // ------------------------------------------------------------------ auteur

    @Test
    void auteur_creation_userCreateEstLeCompteDeLaCle() throws Exception {
        appeler(cles.cle(admin, ECRIRE), "POST", CREATION).andExpect(status().isCreated());

        decomptes.flush();
        assertThat(jdbc.queryForObject("SELECT UserCreate FROM PrjWorkingOut WHERE PrjMarketId = ? AND Sorting = 2",
                String.class, c.lot().toString())).isEqualTo(admin.getDescription());
    }

    @Test
    void auteur_enregistrement_userUpdateEstLeCompteDeLaCle() throws Exception {
        appeler(cles.cle(admin, ECRIRE), "PUT", FICHE).andExpect(status().isOk());

        assertThat(decomptes.lire(c.decompte(), "UserUpdate")).containsEntry("UserUpdate", admin.getDescription());
    }
}
