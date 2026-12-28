package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureControlesDecompte;
import com.tsix.immocrm.fixtures.FixtureControlesDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureDecompteExtras;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static org.assertj.core.api.Assertions.assertThat;

/** Appels et assertions communs aux contrôles des décomptes (FEATURE-mcp-decomptes.md, lot A). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
abstract class SocleControlesDecompte {

    static final String CONTROLES = "/controles";
    static final String CODES_ANOMALIES = "$.anomalies[*].code";
    static final String ERREUR = "ERREUR";
    static final String A_VERIFIER = "A_VERIFIER";

    @Autowired MockMvc mockMvc;
    @Autowired FixtureControlesDecompte controles;
    @Autowired FixtureDecomptes decomptes;
    @Autowired FixtureDecompteExtras extras;

    Chantier c;

    @BeforeEach
    void creerChantier() {
        c = controles.chantier();
    }

    Reponse appeler(RequestPostProcessor qui, String url, String... params) throws Exception {
        decomptes.flush();
        return new AppelsProjet(mockMvc).lire(qui, url, params);
    }

    Reponse fiche(UUID decompte) throws Exception {
        Reponse r = appeler(c.lecteur(), DECOMPTES + "/" + decompte + CONTROLES);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    void aucuneAnomalie(UUID... ids) throws Exception {
        for (UUID id : ids) {
            assertThat(fiche(id).ids(CODES_ANOMALIES)).isEmpty();
        }
    }

    /** Toutes les anomalies du décompte portent ce code et cette gravité, avec un libellé ; il y en a au moins une. */
    Reponse seulCode(UUID decompte, String code, String gravite) throws Exception {
        Reponse r = fiche(decompte);
        assertThat(r.ids(CODES_ANOMALIES)).as(r.corps()).isNotEmpty().containsOnly(code);
        assertThat(r.ids("$.anomalies[*].gravite")).containsOnly(gravite);
        assertThat(r.ids("$.anomalies[*].libelle")).isNotEmpty().allSatisfy(l -> assertThat(l).isNotBlank());
        return r;
    }

    /** {@code attendu} faux : le même montage, dans la tolérance, ne signale rien. */
    void codeOuRien(UUID decompte, boolean attendu, String code, String gravite) throws Exception {
        if (attendu) {
            seulCode(decompte, code, gravite);
        } else {
            aucuneAnomalie(decompte);
        }
    }
}
