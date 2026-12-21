package com.tsix.immocrm.controller.projet;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureDecompteExtras.champs;
import static com.tsix.immocrm.fixtures.FixtureDecompteExtras.json;
import static com.tsix.immocrm.fixtures.FixtureDecomptes.DROIT_MODIFIER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.A_PAYER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * FEATURE-ld1-decompte-retenues.md R2 : {@code ExtraDecompteDto.montantHT} = PU × (1 + FODEC) × qté (même calcul que le TTC),
 * lu dans la réponse de {@code PUT /api/projet/decomptes/{id}} ; taux en % sur le fil.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ExtrasDecompteMontantHtTest {

    private static final String TVA = "0.2";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureProjetLots fixture;
    @Autowired private FixtureDecomptes decomptes;

    private UUID d;
    private RequestPostProcessor modifier;

    @BeforeEach
    void setUp() {
        String jeton = FixtureProjetLots.jeton();
        UUID projet = fixture.projet("PHT-" + jeton);
        UUID lot = fixture.lot(projet, "LHT-" + jeton, fixture.fournisseur("FHT-" + jeton));
        modifier = decomptes.compte(projet, jeton, DROIT_MODIFIER);
        d = fixture.decompte(lot, "HT1-" + jeton, 1, Map.of(TTC, new BigDecimal("1000"), A_PAYER, new BigDecimal("1000")));
        decomptes.ligne(d, decomptes.ligneMarche(lot, 1, "10", "100", TVA), 1, "4", "0", "100", TVA);
    }

    private static BigDecimal lu(String corps, String chemin) {
        Object v = JsonPath.read(corps, chemin);
        return new BigDecimal(String.valueOf(v));
    }

    // R2 : qté 2, PU 100, FODEC 1 %, TVA 20 % → HT 202,00, TTC 242,40 ; FODEC 0 → inchangé 200 / 240 (non-régression).
    @ParameterizedTest
    @CsvSource({"1, 202, 242.4", "0, 200, 240"})
    void r2_montantHT_inclutLeFodec(String fodec, String ht, String ttc) throws Exception {
        String corps = json(champs("extras", List.of(champs("designation", "Charpente", "quantite", new BigDecimal("2"),
                "prixUnitaireHT", new BigDecimal("100"), "tauxTVA", new BigDecimal("20"), "tauxFODEC", new BigDecimal(fodec)))));
        decomptes.flush();

        MockHttpServletResponse r = mockMvc.perform(put(DECOMPTES + "/" + d).contentType(MediaType.APPLICATION_JSON)
                .content(corps).with(modifier)).andReturn().getResponse();

        String reponse = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(reponse).isEqualTo(200);
        assertThat(lu(reponse, "$.extras[0].montantHT")).isEqualByComparingTo(ht);
        assertThat(lu(reponse, "$.extras[0].montantTTC")).isEqualByComparingTo(ttc);
    }
}
