package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.config.EcrituresValidees;
import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.SocleControlesDecompte.CODES_ANOMALIES;
import static com.tsix.immocrm.controller.projet.SocleControlesDecompte.CONTROLES;
import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.NET;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * FEATURE-mcp-decomptes.md D : {@code POST /decomptes/{id}/simulation}, contenu et absence d'écriture. Décompte simulé :
 * 2 × 1000 HT à 20 %, RG 10 % → TTC 2400, RG 240, net 2160. Dans les corps, {@code {l}}, {@code {m}}, {@code {x}} et
 * {@code {r}} = ligne, ligne de bordereau, extra et retenue existants. Refus : {@link SimulationDecompteDroitsTest}.
 */
class SimulationDecompteTest extends SocleSimulationDecompte {

    private static final String QUANTITE_3 = "{\"lignes\":[{\"id\":\"{l}\",\"quantiteSaisie\":3}]}";
    private static final String QUANTITE_8 = "{\"lignes\":[{\"id\":\"{l}\",\"quantiteSaisie\":8}]}";
    private static final String RECHARGEES = "{\"lignes\":[{\"ligneMarcheId\":\"{m}\",\"quantiteSaisie\":3}]}";
    private static final String TAUX_RG_5 = "{\"tauxRetenueGarantie\":5}";
    private static final String EXTRA_AJOUTE = "{\"extras\":[{\"id\":\"{x}\",\"designation\":\"Percement\","
            + "\"quantite\":1,\"prixUnitaireHT\":100,\"tauxTVA\":20},"
            + "{\"designation\":\"Peinture\",\"quantite\":1,\"prixUnitaireHT\":100,\"tauxTVA\":20}]}";
    private static final String EXTRA_SUPPRIME = "{\"extras\":[]}";
    private static final String RETENUE_REMPLACEE = "{\"retenues\":[{\"libelle\":\"Retard\",\"montant\":50}]}";
    private static final String TOUT = "{\"dateDocument\":\"2026-03-20\",\"notes\":\"Simulation\",\"tauxRetenueGarantie\":5,"
            + "\"lignes\":[{\"id\":\"{l}\",\"quantiteSaisie\":3}],\"extras\":[{\"designation\":\"Peinture\",\"quantite\":1,"
            + "\"prixUnitaireHT\":100,\"tauxTVA\":20}],\"retenues\":[{\"libelle\":\"Retard\",\"montant\":50}]}";
    private static final String AVANT = "$.avant";
    private static final String APRES = "$.apres";
    private static final String NET_AVANT = "$.avant.netAPayer";
    private static final String NET_APRES = "$.apres.netAPayer";
    private static final String DEPASSEMENT = "DEPASSEMENT_MARCHE";

    @Autowired private ApplicationEvents evenements;

    private UUID extra;
    private UUID retenue;

    /** Un extra (120 TTC) et une retenue (15) existants. */
    private void avecEnfants() {
        extra = valider(() -> extras.extra(d2, 1, "Percement"));
        retenue = valider(() -> extras.retenue(d2, 1, "Pénalité", "15"));
    }

    private String corps(String modele) {
        return modele.replace("{l}", ligne2.toString()).replace("{m}", c.bordereau().toString())
                .replace("{x}", String.valueOf(extra)).replace("{r}", String.valueOf(retenue));
    }

    private Reponse simulation(String modele) throws Exception {
        Reponse r = simuler(d2, corps(modele), modificateur);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    private Reponse enregistrement(String modele) throws Exception {
        Reponse r = enregistrer(d2, corps(modele), modificateur);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    private Reponse fiche() throws Exception {
        Reponse r = lire("");
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    private List<String> codesControles() throws Exception {
        Reponse r = lire(CONTROLES);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r.ids(CODES_ANOMALIES);
    }

    /** Fiche sans horodatage, ni identifiant des lignes créées par l'appel (tirés au sort à chaque écriture). */
    private Map<String, Object> comparable(Object fiche) {
        Map<String, Object> copie = objet(fiche);
        copie.remove("dateModification");
        copie.remove("modifiePar");
        List<String> connus = List.of(ligne2.toString(), String.valueOf(extra), String.valueOf(retenue));
        for (String liste : List.of("lignes", "extras", "retenues")) {
            copie.put(liste, ((List<?>) copie.get(liste)).stream().map(l -> sansIdTire(objet(l), connus)).toList());
        }
        return copie;
    }

    private static Map<String, Object> sansIdTire(Map<String, Object> ligne, List<String> connus) {
        ligne.computeIfPresent("id", (cle, id) -> connus.contains(String.valueOf(id)) ? id : "créé");
        return ligne;
    }

    private static Map<String, Object> objet(Object json) {
        Map<String, Object> copie = new LinkedHashMap<>();
        ((Map<?, ?>) json).forEach((cle, valeur) -> copie.put(String.valueOf(cle), valeur));
        return copie;
    }

    // ------------------------------------------------------------------ contenu

    @Test
    void quantite_avantGardeLAncienne_apresPorteLaNouvelle() throws Exception {
        Reponse r = simulation(QUANTITE_3);

        assertThat(r.nombre("$.avant.lignes[0].quantiteSaisie")).isEqualByComparingTo("2");
        assertThat(r.nombre("$.avant.montantTTC")).isEqualByComparingTo("2400");
        assertThat(r.nombre(NET_AVANT)).isEqualByComparingTo("2160");
        assertThat(r.nombre("$.apres.lignes[0].quantiteSaisie")).isEqualByComparingTo("3");
        assertThat(r.nombre("$.apres.montantTTC")).isEqualByComparingTo("3600");
        assertThat(r.nombre("$.apres.retenueGarantie")).isEqualByComparingTo("360");
        assertThat(r.nombre(NET_APRES)).isEqualByComparingTo("3240");
    }

    /** RG cumulative : 5 % du cumul TTC 7200, moins 480 déjà retenus au décompte 1. */
    @Test
    void taux_retenueDeGarantieA5PourCent() throws Exception {
        Reponse r = simulation(TAUX_RG_5);

        assertThat(r.nombre("$.avant.tauxRetenueGarantie")).isEqualByComparingTo("10");
        assertThat(r.nombre(NET_AVANT)).isEqualByComparingTo("2160");
        assertThat(r.nombre("$.apres.tauxRetenueGarantie")).isEqualByComparingTo("5");
        assertThat(r.nombre("$.apres.retenueGarantie")).isEqualByComparingTo("-120");
        assertThat(r.nombre(NET_APRES)).isEqualByComparingTo("2520");
    }

    @Test
    void retenue_ajoutee_deduiteDuNet() throws Exception {
        Reponse r = simulation(RETENUE_REMPLACEE);

        assertThat(r.ids("$.avant.retenues[*].libelle")).isEmpty();
        assertThat(r.ids("$.apres.retenues[*].libelle")).containsExactly("Retard");
        assertThat(r.nombre(NET_APRES)).isEqualByComparingTo("2110");
    }

    @Test
    void extra_ajoute_absentDeAvant_presentDansApres() throws Exception {
        avecEnfants();

        Reponse r = simulation(EXTRA_AJOUTE);

        assertThat(r.ids("$.avant.extras[*].designation")).containsExactly("Percement");
        assertThat(r.ids("$.apres.extras[*].designation")).containsExactlyInAnyOrder("Percement", "Peinture");
        assertThat(r.nombre("$.apres.travauxSupplementaires")).isEqualByComparingTo("240");
    }

    /** Un extra absent du corps est supprimé : {@code avant} le montre encore. */
    @Test
    void extra_absentDuCorps_supprimeDansApres_presentDansAvant() throws Exception {
        avecEnfants();

        Reponse r = simulation(EXTRA_SUPPRIME);

        assertThat(r.ids("$.avant.extras[*].id")).containsExactly(extra.toString());
        assertThat(r.ids("$.apres.extras[*].id")).isEmpty();
        assertThat(lire("").ids("$.extras[*].id")).containsExactly(extra.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {VIDE, QUANTITE_3, RECHARGEES, TAUX_RG_5, EXTRA_AJOUTE, EXTRA_SUPPRIME, RETENUE_REMPLACEE, TOUT})
    void avant_egaleLaFicheLueAvant_etApres_egaleLaReponseDuPut(String modele) throws Exception {
        avecEnfants();
        Object ficheAvant = fiche().valeur("$");

        Reponse r = simulation(modele);
        Reponse put = enregistrement(modele);

        assertThat(r.valeur(AVANT)).isEqualTo(ficheAvant);
        assertThat(comparable(r.valeur(APRES))).isEqualTo(comparable(put.valeur("$")));
    }

    @Test
    void deuxSimulationsDeSuite_memeResultat() throws Exception {
        avecEnfants();

        Reponse premiere = simulation(TOUT);
        Reponse seconde = simulation(TOUT);

        assertThat(seconde.valeur(AVANT)).isEqualTo(premiere.valeur(AVANT));
        assertThat(comparable(seconde.valeur(APRES))).isEqualTo(comparable(premiere.valeur(APRES)));
    }

    // ------------------------------------------------------------------ rien n'est écrit

    @ParameterizedTest
    @ValueSource(strings = {VIDE, QUANTITE_3, RECHARGEES, TAUX_RG_5, EXTRA_AJOUTE, EXTRA_SUPPRIME, RETENUE_REMPLACEE, TOUT})
    void rienEcrit_niBase_niAudit_niCopie(String modele) throws Exception {
        avecEnfants();
        Map<String, String> avant = photo();
        evenements.clear();

        simulation(modele);

        assertThat(photo()).isEqualTo(avant);
        assertThat(evenements.stream(EcrituresValidees.class)).isEmpty();
    }

    /** Témoin : le même corps par PUT change la photo, l'audit et la collecte ; le test précédent peut donc échouer. */
    @Test
    void temoin_putDuMemeCorps_ecritBaseAuditEtCopie() throws Exception {
        avecEnfants();
        Map<String, String> avant = photo();
        int traces = traces();
        evenements.clear();

        enregistrement(TOUT);

        Map<String, String> apres = photo();
        for (String table : List.of("PrjWorkingOut", "PrjWorkingOutLine", "PrjWorkingOutLineExtra", "PrjWorkingOutRetainedLine")) {
            assertThat(apres.get(table)).as(table).isNotEqualTo(avant.get(table));
        }
        assertThat(traces()).isGreaterThan(traces);
        assertThat(evenements.stream(EcrituresValidees.class)).isNotEmpty();
    }

    // ------------------------------------------------------------------ anomalies

    /** Marché de 10, 4 antérieurs : 8 dépasse de 2 × 1000 HT. L'anomalie n'existe que dans l'aperçu. */
    @Test
    void anomalies_depassementProvoqueParLaSimulation_absentEnsuiteDesControles() throws Exception {
        Reponse r = simulation(QUANTITE_8);

        assertThat(r.ids(CODES_ANOMALIES)).containsExactly(DEPASSEMENT);
        assertThat(r.nombre("$.anomalies[0].impactHT")).isEqualByComparingTo("2000");
        assertThat(r.valeur("$.anomalies[0].gravite")).isEqualTo("A_VERIFIER");
        assertThat(codesControles()).isEmpty();
    }

    /** {@code {}} recalcule : l'erreur stockée est dans {@code avant} et les contrôles, plus dans l'état d'après. */
    @Test
    void corpsVide_recalcule_anomaliesDeLEtatApres() throws Exception {
        validerSansRetour(() -> controles.decaler(d2, NET, "7"));
        List<String> stockees = codesControles();

        Reponse r = simulation(VIDE);

        assertThat(stockees).isNotEmpty();
        assertThat(r.nombre(NET_AVANT)).isEqualByComparingTo("2167");
        assertThat(r.nombre(NET_APRES)).isEqualByComparingTo("2160");
        assertThat(r.ids(CODES_ANOMALIES)).isEmpty();
        assertThat(codesControles()).isEqualTo(stockees);
    }

    /** Témoin : après un vrai PUT, les contrôles rendent ce que la simulation doit annoncer. */
    @Test
    void temoin_controlesApresPut() throws Exception {
        validerSansRetour(() -> controles.decaler(d2, NET, "7"));

        enregistrement(VIDE);
        List<String> apresVide = codesControles();
        enregistrement(QUANTITE_8);

        assertThat(apresVide).isEmpty();
        assertThat(codesControles()).containsExactly(DEPASSEMENT);
    }
}
