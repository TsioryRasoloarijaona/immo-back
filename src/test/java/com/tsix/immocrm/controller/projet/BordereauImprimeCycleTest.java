package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.Ligne;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.GROUPES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * FEATURE-ld2-bordereau-fodec.md R2 : un chapitre pris dans un cycle de ParentId est imprimé comme une racine ;
 * chaque chapitre et chaque ligne apparaissent autant de fois que dans le même bordereau sans cycle (> 0), pied = Σ.
 * Le code d'un chapitre ou d'une ligne figure aussi dans sa description (« Groupe X », « Ligne X ») : on compare
 * donc au jumeau acyclique plutôt qu'à « exactement 1 ».
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BordereauImprimeCycleTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureBordereauxEcriture b;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;

    private String jeton;
    private UUID projet;
    private UUID statut;
    private UUID categorie;
    private RequestPostProcessor imprimeur;

    @BeforeEach
    void setUp() {
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        b.tableVentilation();
        projet = lots.projet("PBY-" + jeton);
        statut = parite.statut(ENTREPRENEURS, "BDY-" + jeton);
        categorie = b.categorie("BCY-" + jeton);
        imprimeur = decomptes.compte(projet, jeton + "Y", DROIT_IMPRESSION);
    }

    private UUID lot(String code) {
        UUID lot = parite.lot(projet, code + "-" + jeton, ENTREPRENEURS, statut);
        b.defauts(lot, "0.2", categorie);
        return lot;
    }

    private String code(String prefixe) {
        return prefixe + "-" + jeton;
    }

    private void parent(UUID chapitre, UUID parent) {
        em.flush();
        jdbc.update("UPDATE " + GROUPES_DEFINITIF + " SET ParentId = ? WHERE PKey = ?", parent.toString(), chapitre.toString());
        em.clear();
    }

    private String texte(UUID lot) throws Exception {
        decomptes.flush();
        MockHttpServletResponse r = executer(mockMvc,
                get("/api/projet/lots/{id}/impressions/{code}.pdf", lot, "bordereau").with(imprimeur)).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    private static int occurrences(String texte, String motif) {
        int n = 0;
        for (int i = texte.indexOf(motif); i >= 0; i = texte.indexOf(motif, i + motif.length())) {
            n++;
        }
        return n;
    }

    /** Lot : chapitre A racine (ligne LA, PU 100), chapitre B enfant de A (ligne LB, PU 200) ; renvoie {lot, A, B}. */
    private List<UUID> deuxChapitres(String codeLot) {
        UUID lot = lot(codeLot);
        UUID a = b.groupe(GROUPES_DEFINITIF, lot, null, 1, code("CYA"), false);
        UUID bb = b.groupe(GROUPES_DEFINITIF, lot, a, 2, code("CYB"), false);
        b.ligne(LIGNES_DEFINITIF, new Ligne(lot, a, 1, code("LYA"), "1", "100", categorie, false));
        b.ligne(LIGNES_DEFINITIF, new Ligne(lot, bb, 1, code("LYB"), "1", "200", categorie, false));
        return List.of(lot, a, bb);
    }

    private void memesOccurrences(String cycle, String temoin, List<String> codes) {
        SoftAssertions.assertSoftly(s -> {
            for (String c : codes) {
                s.assertThat(occurrences(temoin, c)).as("témoin " + c).isPositive();
                s.assertThat(occurrences(cycle, c)).as("cycle " + c).isEqualTo(occurrences(temoin, c));
            }
        });
    }

    // R2 (a) : A parent de B et B parent de A → les 2 chapitres et les 2 lignes une fois chacun, pied HT 300 / TTC 360.
    @Test
    void r2_cycleDeDeuxChapitres_chaqueChapitreEtLigneUneFois_piedEgalSomme() throws Exception {
        List<UUID> temoin = deuxChapitres("CY1");
        String texteTemoin = texte(temoin.get(0));
        List<UUID> cycle = deuxChapitres("CY2");
        parent(cycle.get(1), cycle.get(2));

        String texteCycle = texte(cycle.get(0));

        memesOccurrences(texteCycle, texteTemoin, List.of(code("CYA"), code("CYB"), code("LYA"), code("LYB")));
        assertThat(texteCycle).contains("300,00").contains("360,00");
    }

    // R2 (b) : chapitre parent de lui-même → présent une fois avec sa ligne, pied HT 100 / TTC 120.
    @Test
    void r2_chapitreParentDeLuiMeme_chapitreEtLigneUneFois_piedEgalSomme() throws Exception {
        UUID lotTemoin = lot("CY3");
        UUID racine = b.groupe(GROUPES_DEFINITIF, lotTemoin, null, 1, code("CYS"), false);
        b.ligne(LIGNES_DEFINITIF, new Ligne(lotTemoin, racine, 1, code("LYS"), "1", "100", categorie, false));
        String texteTemoin = texte(lotTemoin);

        UUID lotCycle = lot("CY4");
        UUID soi = b.groupe(GROUPES_DEFINITIF, lotCycle, null, 1, code("CYS"), false);
        b.ligne(LIGNES_DEFINITIF, new Ligne(lotCycle, soi, 1, code("LYS"), "1", "100", categorie, false));
        parent(soi, soi);

        String texteCycle = texte(lotCycle);

        memesOccurrences(texteCycle, texteTemoin, List.of(code("CYS"), code("LYS")));
        assertThat(texteCycle).contains("100,00").contains("120,00");
    }
}
