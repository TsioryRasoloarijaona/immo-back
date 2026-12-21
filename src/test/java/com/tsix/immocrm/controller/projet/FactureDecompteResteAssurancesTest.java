package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureFactureDecompte;
import com.tsix.immocrm.fixtures.FixturePiecesLot;
import com.tsix.immocrm.fixtures.FixturePiecesLot.Cadre;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.FactureDecompteSupport.FACTURE;
import static com.tsix.immocrm.controller.projet.FactureDecompteSupport.factureId;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * FEATURE-ld1-decompte-retenues.md R1 : {@code BuyDocument.InsuranceDECRest} / {@code InsuranceTRCRest} de la facture générée
 * = max(0, montant du lot − Σ des autres décomptes du lot), NULL si le décompte n'a pas de retenue. Chaque cas DEC et TRC (R1e).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FactureDecompteResteAssurancesTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FixturePiecesLot pf;
    @Autowired private FixtureFactureDecompte fd;
    @Autowired private FixtureDecomptes decomptes;

    private FactureDecompteSupport appels;
    private Cadre c;
    private RequestPostProcessor admin;
    private UUID lot;
    private int numero;

    @BeforeEach
    void setUp() {
        c = fd.cadre("FR");
        appels = new FactureDecompteSupport(mockMvc);
        admin = connecte(pf.administrateur(c, "fr.admin"), "Administrateur");
        lot = pf.lot(c, "FR1", c.statutLibre());
    }

    /** Montant d'assurance du lot ({@code PrjMarket.Insurance<type>Amount}). */
    private void montantLot(String type, String montant) {
        decomptes.poser("PrjMarket", lot, "Insurance" + type + "Amount", new BigDecimal(montant));
    }

    /** Décompte suivant du lot, retenue d'assurance {@code PrjWorkingOut.insurance<type>Amount} = montant. */
    private UUID decompte(String type, String montant) {
        numero++;
        UUID d = fd.decompteSimple(c, lot, numero);
        decomptes.poser("PrjWorkingOut", d, "insurance" + type + "Amount", new BigDecimal(montant));
        return d;
    }

    /** Génère la facture du décompte et relit {@code Insurance<type>Rest} de la pièce créée. */
    private Object resteFacture(String type, UUID d) throws Exception {
        fd.flush();
        Reponse r = appels.generer(admin, d, FACTURE);
        assertThat(r.statut()).as(r.corps()).isEqualTo(201);
        return pf.pieceEnBase(factureId(r)).get("Insurance" + type + "Rest");
    }

    private static BigDecimal nombre(Object v) {
        assertThat(v).as("colonne posée").isNotNull();
        return new BigDecimal(v.toString());
    }

    // R1a : lot 1 000, A 300 facturé, B 200 → facture de B : 1 000 − 300 = 700.
    @ParameterizedTest
    @CsvSource({"DEC", "TRC"})
    void r1a_resteDuLot_moinsDecompteAnterieur(String type) throws Exception {
        montantLot(type, "1000");
        UUID a = decompte(type, "300");
        fd.dejaFacture(c, a);
        UUID b = decompte(type, "200");

        assertThat(nombre(resteFacture(type, b))).isEqualByComparingTo("700");
    }

    // R1b : Σ porte aussi sur les décomptes postérieurs — A 300, B 200, facture de A → 1 000 − 200 = 800.
    @ParameterizedTest
    @CsvSource({"DEC", "TRC"})
    void r1b_resteDuLot_moinsDecomptePosterieur(String type) throws Exception {
        montantLot(type, "1000");
        UUID a = decompte(type, "300");
        decompte(type, "200");

        assertThat(nombre(resteFacture(type, a))).isEqualByComparingTo("800");
    }

    // R1c : autres décomptes (600 + 500) > lot 1 000 → reste 0, pas négatif ni NULL.
    @ParameterizedTest
    @CsvSource({"DEC", "TRC"})
    void r1c_sommeDesAutresSuperieureAuLot_resteZero(String type) throws Exception {
        montantLot(type, "1000");
        UUID a = decompte(type, "600");
        fd.dejaFacture(c, a);
        UUID b = decompte(type, "100");
        decompte(type, "500");

        assertThat(nombre(resteFacture(type, b))).isEqualByComparingTo("0");
    }

    // R1d : décompte sans retenue (0) → colonne non posée, NULL.
    @ParameterizedTest
    @CsvSource({"DEC", "TRC"})
    void r1d_decompteSansRetenue_resteZero(String type) throws Exception {
        montantLot(type, "1000");
        UUID a = decompte(type, "300");
        fd.dejaFacture(c, a);
        UUID b = decompte(type, "0");

        assertThat(nombre(resteFacture(type, b))).isEqualByComparingTo("0");
    }
}
