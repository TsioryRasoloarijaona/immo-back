package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureControlesDecompte;
import com.tsix.immocrm.fixtures.FixtureControlesDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureDecompteExtras;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_MODIFIER;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Socle de la simulation (FEATURE-mcp-decomptes.md D). Jamais {@code @Transactional} : une transaction de test masquerait
 * un commit. Fixtures validées, base relue hors transaction, tout est effacé en {@code @AfterEach}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(CollecteurBranche.class)
@RecordApplicationEvents
abstract class SocleSimulationDecompte {

    static final String SIMULATION = "/simulation";
    static final String VIDE = "{}";

    private static final Logger log = LoggerFactory.getLogger(SocleSimulationDecompte.class);
    private static final String PREVISIONS = "PrjMarketPaymentPrevision";
    private static final String LOTS_DU_PROJET = "SELECT PKey FROM PrjMarket WHERE PrjProjectId = ?";
    private static final String DU_LOT = " WHERE PrjMarketId IN (" + LOTS_DU_PROJET + ")";
    private static final String DU_DECOMPTE = " WHERE PrjWorkingOutId IN (SELECT PKey FROM PrjWorkingOut" + DU_LOT + ")";
    private static final List<String> ENFANTS_DECOMPTE = List.of("PrjWorkingOutLine", "PrjWorkingOutLineExtra",
            "PrjWorkingOutRetainedLine");

    @Autowired MockMvc mockMvc;
    @Autowired FixtureControlesDecompte controles;
    @Autowired FixtureDecomptes decomptes;
    @Autowired FixtureDecompteExtras extras;
    @Autowired FixtureProjetLots lots;
    @Autowired private DataSource dataSource;
    @Autowired private PlatformTransactionManager gestionnaire;

    private final List<UUID> projets = new ArrayList<>();
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;

    Chantier c;
    UUID d1;
    /** Dernier décompte du lot, non facturé : 2 × 1000 HT, 4 antérieurs, marché de 10. */
    UUID d2;
    UUID ligne2;
    /** Compte habilité portant le seul droit de modifier. */
    RequestPostProcessor modificateur;

    @BeforeEach
    void creerDecomptes() {
        jdbc = new JdbcTemplate(dataSource);
        transactions = new TransactionTemplate(gestionnaire);
        c = valider(controles::chantier);
        projets.add(c.projet());
        d1 = valider(() -> controles.decompte(c, 1, "4", "0"));
        d2 = valider(() -> controles.sansLigne(c, 2, "2"));
        ligne2 = valider(() -> controles.ligne(c, d2, "2", "4"));
        modificateur = connecte(compte(DROIT_MODIFIER), "Commercial");
        if (existe(PREVISIONS)) {
            jdbc.update("INSERT INTO PrjMarketPaymentPrevision (PKey, PaymentDate, Amount, Description, PrjMarketId, Achievement)"
                    + " VALUES (?, ?, 1, N'Ancien calcul', ?, 0)", UUID.randomUUID().toString(),
                    Timestamp.valueOf(LocalDate.of(2026, 1, 1).atStartOfDay()), c.lot().toString());
        }
    }

    /** Fixture validée pour de bon : la requête HTTP suivante la lit depuis une autre transaction. */
    <T> T valider(Supplier<T> fixture) {
        return transactions.execute(t -> fixture.get());
    }

    void validerSansRetour(Runnable fixture) {
        transactions.executeWithoutResult(t -> fixture.run());
    }

    AdmUser compte(String... droits) {
        return valider(() -> decomptes.utilisateur(c.projet(), c.jeton(), droits));
    }

    /** Tous les droits de modifier, mais habilité sur un autre projet que celui du décompte. */
    AdmUser compteAutreProjet() {
        UUID autre = valider(() -> lots.projet("PSA-" + c.jeton()));
        projets.add(autre);
        return valider(() -> decomptes.utilisateur(autre, c.jeton() + "H", DROIT_MODIFIER));
    }

    // ------------------------------------------------------------------ appels

    Reponse simuler(UUID decompte, String corps, RequestPostProcessor qui) throws Exception {
        return envoyer(post(DECOMPTES + "/" + decompte + SIMULATION).with(qui), corps);
    }

    Reponse enregistrer(UUID decompte, String corps, RequestPostProcessor qui) throws Exception {
        return envoyer(put(DECOMPTES + "/" + decompte).with(qui), corps);
    }

    Reponse envoyer(MockHttpServletRequestBuilder requete, String corps) throws Exception {
        MockHttpServletResponse r = mockMvc.perform(requete.contentType(MediaType.APPLICATION_JSON).content(corps))
                .andReturn().getResponse();
        return new Reponse(r.getStatus(), r.getContentAsString(StandardCharsets.UTF_8));
    }

    Reponse lire(String chemin) throws Exception {
        return new AppelsProjet(mockMvc).lire(modificateur, DECOMPTES + "/" + d2 + chemin);
    }

    // ------------------------------------------------------------------ base relue par une connexion neuve

    /** Toutes les colonnes de tout ce que l'enregistrement peut écrire, plus la trace d'audit du chantier. */
    Map<String, String> photo() {
        Map<String, String> etat = new LinkedHashMap<>();
        String projet = c.projet().toString();
        etat.put("PrjMarket", json("PrjMarket WHERE PrjProjectId = ?", projet));
        for (String table : List.of("PrjMarketLine", "PrjWorkingOut", PREVISIONS)) {
            etat.put(table, existe(table) ? json(table + DU_LOT, projet) : null);
        }
        ENFANTS_DECOMPTE.forEach(table -> etat.put(table, json(table + DU_DECOMPTE, projet)));
        etat.put("AdmSequence", json("AdmSequence"));
        etat.put("AdmWebHistorics", String.valueOf(traces()));
        return etat;
    }

    /** Lignes d'audit du décompte, du lot, ou signées par un compte du test (libellé portant le jeton). */
    int traces() {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM AdmWebHistorics WHERE ObjectId IN (?, ?) OR ParentObjectId IN (?, ?)
                    OR UserDescription LIKE ?""", Integer.class, d2.toString(), c.lot().toString(), d2.toString(),
                c.lot().toString(), "%" + c.jeton() + "%");
        return n == null ? 0 : n;
    }

    private String json(String source, Object... parametres) {
        return jdbc.queryForObject("SELECT (SELECT * FROM " + source + " ORDER BY PKey ASC FOR JSON PATH, INCLUDE_NULL_VALUES)",
                String.class, parametres);
    }

    private boolean existe(String table) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE name = ?", Integer.class, table);
        return n != null && n > 0;
    }

    // ------------------------------------------------------------------ nettoyage

    @AfterEach
    void nettoyer() {
        projets.forEach(p -> nettoyerProjet(p.toString()));
    }

    private void nettoyerProjet(String projet) {
        List<String> comptes = ids("AdmUserId", "AdmUserHabilitation WHERE PrjProjectId = ?", projet);
        List<String> factures = ids("BuyDocumentId", "PrjWorkingOut" + DU_LOT, projet);
        List<String> tiers = new ArrayList<>(ids("CfgSupplierId", "PrjMarket WHERE PrjProjectId = ?", projet));
        List<String> roles = new ArrayList<>();
        for (String compte : comptes) {
            tiers.addAll(ids("CfgEmployeeId", "AdmUser WHERE PKey = ?", compte));
            roles.addAll(ids("AdmRoleId", "AdmUserRole WHERE AdmUserId = ?", compte));
        }
        Set<String> traces = new LinkedHashSet<>(List.of(projet));
        List.of(comptes, factures, tiers, roles).forEach(traces::addAll);
        traces.addAll(ids("PKey", "PrjMarket WHERE PrjProjectId = ?", projet));
        traces.addAll(ids("PKey", "PrjWorkingOut" + DU_LOT, projet));
        ENFANTS_DECOMPTE.forEach(table -> traces.addAll(ids("PKey", table + DU_DECOMPTE, projet)));

        ENFANTS_DECOMPTE.forEach(table -> effacer("DELETE FROM " + table + DU_DECOMPTE, projet));
        effacer("DELETE FROM PrjWorkingOut" + DU_LOT, projet);
        factures.forEach(f -> effacer("DELETE FROM BuyDocument WHERE PKey = ?", f));
        if (existe(PREVISIONS)) {
            effacer("DELETE FROM PrjMarketPaymentPrevision" + DU_LOT, projet);
        }
        effacer("DELETE FROM PrjMarketLine" + DU_LOT, projet);
        effacer("DELETE FROM PrjMarket WHERE PrjProjectId = ?", projet);
        for (String compte : comptes) {
            effacer("DELETE FROM AppApiClient WHERE AdmUserId = ?", compte);
            effacer("DELETE FROM AdmUserHabilitation WHERE AdmUserId = ?", compte);
            effacer("DELETE FROM AdmUserRole WHERE AdmUserId = ?", compte);
            effacer("DELETE FROM AdmUser WHERE PKey = ?", compte);
        }
        for (String role : roles) {
            effacer("DELETE FROM AdmRight WHERE AdmRoleId = ?", role);
            effacer("DELETE FROM AdmRole WHERE PKey = ?", role);
        }
        effacer("DELETE FROM PrjProject WHERE PKey = ?", projet);
        tiers.forEach(t -> effacer("DELETE FROM CfgTier WHERE PKey = ?", t));
        traces.forEach(id -> effacer("DELETE FROM AdmWebHistorics WHERE ObjectId = ? OR ParentObjectId = ?", id, id));
        effacer("DELETE FROM AdmWebHistorics WHERE UserDescription LIKE ?", "%" + c.jeton() + "%");
    }

    private List<String> ids(String colonne, String source, String id) {
        return jdbc.queryForList("SELECT CAST(" + colonne + " AS varchar(36)) FROM " + source, String.class, id).stream()
                .filter(v -> v != null).distinct().toList();
    }

    /** Nettoyage au mieux : une table annexe ne doit pas faire échouer un test déjà jugé. */
    private void effacer(String sql, Object... parametres) {
        try {
            jdbc.update(sql, parametres);
        } catch (DataAccessException e) {
            log.warn("Nettoyage incomplet ({}) : {}", sql, e.getMessage());
        }
    }
}
