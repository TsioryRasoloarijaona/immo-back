package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.qui;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Revue IMP-5b : texte de la lettre CHOIX = modèle OMRAN BuySelectionSupplierChoice (décision 4, parité stricte). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDiaRevueTest {

    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/choix-fournisseur.pdf";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;

    private Cadre c;
    private RequestPostProcessor compte;

    @BeforeEach
    void setUp() {
        c = b.cadre("IDIA");
        compte = qui(demandes.libre(c, "imp5b.revue." + c.jeton(), List.of(DROIT_LECTURE, DROIT_LECTURE + ".toolPrint")));
    }

    @Test
    void choix_corpsDeLettre_identiqueAuModeleOmran() throws Exception {
        UUID dia = demandes.demande(c, c.code("LTR"), c.prep());
        UUID t = achat.fournisseur("TA-" + c.jeton(), "Fournisseur A " + c.jeton());
        b.preselection(dia, t, LocalDate.of(2026, 3, 20));
        UUID offre = b.offre(dia, t, c.code("OA"), true);
        b.ligneOffre(offre, 1, "L1", "450", "0");
        achat.montants(offre, "450", "540", "540");

        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, dia).with(compte)).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertThat(texte)
                .contains(compact("La Présidente Directrice Générale de la Société"))
                .contains(compact("Du Pôle de Compétitivité Monastir-El Fejja"))
                .contains(compact("Suite à votre participation à la consultation citée en objet, j'ai l'honneur de vous"
                        + " informer que votre offre d'un montant de"))
                .contains(compact("dt TTC a été retenue."))
                .contains(compact("A ce titre je vous prie de prendre l'attache des services de mfcpole pour finaliser"
                        + " les démarches d'usage."))
                .contains(compact("Veuillez agréer Monsieur, mes salutations distinguées"))
                .doesNotContain(compact("Nous avons l'honneur"));
    }
}
