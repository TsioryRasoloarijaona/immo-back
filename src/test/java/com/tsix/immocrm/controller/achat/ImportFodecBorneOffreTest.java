package com.tsix.immocrm.controller.achat;

import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.JsonPathException;
import com.tsix.immocrm.controller.achat.DemandesAchatAppels.Reponse;
import com.tsix.immocrm.fixtures.ClasseurDeTest;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.controller.achat.DemandesAchatAppels.RACINE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.qui;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** FEATURE-ld2-bordereau-fodec.md R3 : FODEC importé (en %) borné à [0 ; 100] dans l'import des prix d'une offre DIA. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImportFodecBorneOffreTest {

    private static final String MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final List<String> ENTETES = List.of("O.D.T.", "Code", "Description", "Unité", "Quantité", "P.U. HT", "TVA",
            "Remise", "FODEC", "P.U. TTC", "Notes", "Code groupe");
    private static final String LIGNE_OFFRE = "SELECT * FROM BuyDocumentLine WHERE PKey = ?";
    private static final String FODEC = "FODECRatio";
    private static final String A1 = "A1";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;

    private Cadre c;
    private RequestPostProcessor qLibre;

    @BeforeEach
    void setUp() {
        c = b.cadre("FB");
        qLibre = qui(b.libre(c, "ld2.fb.libre." + c.jeton()));
    }

    private record Offre(UUID dia, UUID offre) {
    }

    private Offre offre(String suffixe) {
        UUID dia = demandes.demande(c, c.code(suffixe), c.prep());
        UUID tiers = achat.fournisseur("T" + suffixe + "-" + c.jeton(), "Fournisseur " + suffixe + " " + c.jeton());
        b.preselection(dia, tiers, LocalDate.of(2026, 3, 20));
        return new Offre(dia, b.offre(dia, tiers, c.code("O" + suffixe), false));
    }

    /** Rangée au format LC2 : quantité 1, PU HT 100, TVA 20 %, remise 0, FODEC en pourcentage. */
    private static byte[] classeur(Object fodec) {
        return ClasseurDeTest.xlsx(ENTETES, List.of(
                ClasseurDeTest.ligne(null, A1, "Article " + A1, "U", 1, 100, 20, 0, fodec, null, null, null)));
    }

    private Reponse importer(Offre o, byte[] octets) throws Exception {
        MockMultipartFile fichier = new MockMultipartFile("fichier", "offre.xlsx", MIME_XLSX, octets);
        MockHttpServletResponse r = mockMvc.perform(multipart(RACINE + "/" + o.dia() + "/offres/" + o.offre() + "/import")
                .file(fichier).with(qLibre)).andReturn().getResponse();
        return new Reponse(r.getStatus(), r.getContentAsString(StandardCharsets.UTF_8));
    }

    private static String detail(Reponse r) {
        if (r.corps() == null || r.corps().isBlank()) {
            return null;
        }
        try {
            return JsonPath.read(r.corps(), "$.detail");
        } catch (JsonPathException e) {
            return null;
        }
    }

    private Object fodecApresRefus(UUID ligne) {
        return b.lignesApresRefus(LIGNE_OFFRE, ligne.toString()).getFirst().get(FODEC);
    }

    private void refuse(String suffixe, Object fodec) throws Exception {
        Offre o = offre(suffixe);
        UUID a1 = b.ligneOffre(o.offre(), 1, A1, "5", "0");

        Reponse refus = importer(o, classeur(fodec));
        Object apres = fodecApresRefus(a1);

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(refus.statut()).as(refus.corps()).isEqualTo(400);
            s.assertThat(detail(refus)).contains(A1);
            s.assertThat((BigDecimal) apres).isEqualByComparingTo("0");
        });
    }

    // R3 : FODEC −10 % → 400 nommant le code A1, base inchangée.
    @Test
    void r3_importOffre_fodecNegatif_400_detailNommeLeCode_rienNEstEcrit() throws Exception {
        refuse("FN", -10);
    }

    // R3 : FODEC 150 % (> 100) → 400 nommant A1, base inchangée.
    @Test
    void r3_importOffre_fodecSuperieurA100_400_detailNommeLeCode_rienNEstEcrit() throws Exception {
        refuse("FS", 150);
    }

    // R3 : témoin, FODEC 100 % (borne incluse) accepté et écrit en fraction.
    @Test
    void r3_importOffre_fodecEgalA100_accepte() throws Exception {
        Offre o = offre("FC");
        UUID a1 = b.ligneOffre(o.offre(), 1, A1, "5", "0");

        Reponse r = importer(o, classeur(100));

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        assertThat((BigDecimal) b.lignes(LIGNE_OFFRE, a1.toString()).getFirst().get(FODEC)).isEqualByComparingTo("1");
    }
}
