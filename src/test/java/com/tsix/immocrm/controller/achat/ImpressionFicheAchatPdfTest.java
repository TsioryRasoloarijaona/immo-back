package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureAchat.Piece;
import com.tsix.immocrm.fixtures.FixtureAchat.ReglementPointe;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Rendu « FICHE » des factures, avoirs et pièces à payer, et « VIREMENT » = paiement-approuve.pdf —
 * FEATURE-imp1-impression-factures.md R3, R4. Texte du PDF comparé sans blancs ({@code compact}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionFicheAchatPdfTest {

    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String PAIEMENT_APPROUVE = "/api/achat/documents/{id}/paiement-approuve.pdf";
    private static final String ROLE = "Commercial";
    private static final String FICHE = "fiche";
    private static final String NET_A_PAYER = "Net à payer";
    private static final String RETENUE_GARANTIE = "Retenue de garantie";
    private static final String RESTE_A_REGLER = "Reste à régler";
    private static final String STL_SETTLEMENT = "StlSettlement";
    private static final String DESCRIPTION = "Description";
    private static final LocalDate DATE_PIECE = LocalDate.of(2026, 5, 4);
    /** « Edité le jj/mm/aaaa hh:mm[:ss] » : seule partie qui peut changer entre deux rendus. */
    private static final String HORODATAGE = "\\d{2}/\\d{2}/\\d{4}\\s*\\d{2}:\\d{2}(:\\d{2})?";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private String jeton;
    private UUID societe;
    private UUID projet;
    private UUID fournisseur;
    private String nom;
    private AdmUser compte;

    @BeforeEach
    void setUp() {
        jeton = FixtureAchat.jeton("IMF");
        societe = fixture.societe("SOC-" + jeton);
        projet = fixture.projet("P-" + jeton, societe);
        nom = "Fournisseur " + jeton;
        fournisseur = fixture.fournisseur("FOU-" + jeton, nom);
        compte = fixture.compte("IMF-" + jeton, ROLE);
        fixture.habiliterSociete(compte, societe);
        fixture.habiliter(compte, projet);
        fixture.droitOmran(compte, "Yes.Stl.Front.Debit.InvoiceList.toolPrint");
        fixture.droitOmran(compte, "Yes.Stl.Front.Debit.RefundList.toolPrint");
        fixture.droitOmran(compte, "Yes.Stl.Front.Debit.DocumentToPayList.toolPrint");
    }

    private String code(String suffixe) {
        return "26/" + jeton + suffixe;
    }

    /** Pièce de la nature donnée : HT 1 000, TTC 1 200, net à payer 1 187,35, une ligne « Beton ». */
    private UUID piece(String suffixe, String nature, UUID lot) {
        UUID id = fixture.piece(Piece.facture(code(suffixe), DATE_PIECE, fournisseur, nom, societe, projet,
                new BigDecimal("1200")).nature(nature).lot(lot));
        fixture.montants(id, "1000", "1200", "1187.35");
        fixture.ligne(id, 1, "Beton " + jeton, "M3", new BigDecimal("4"), new BigDecimal("250"), new BigDecimal("0.2"));
        return id;
    }

    private MockHttpServletResponse appeler(String route, Object... variables) throws Exception {
        return executer(mockMvc, get(route, variables).with(connecte(compte, ROLE))).getResponse();
    }

    private String texte(String route, Object... variables) throws Exception {
        MockHttpServletResponse r = appeler(route, variables);
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return textePdf(r.getContentAsByteArray());
    }

    private String fiche(UUID id) throws Exception {
        return compact(texte(IMPRESSION, id, FICHE));
    }

    private void assertEssentiel(String texte, String suffixe) {
        assertThat(texte).contains(compact(code(suffixe)), compact(nom), compact("Beton " + jeton),
                compact(NET_A_PAYER), "1187,35");
    }

    // ------------------------------------------------------------------ R4 contenu commun aux trois natures

    // R4 : facture → code, fournisseur, une ligne, « Net à payer » et sa valeur.
    @Test
    void r4_facture_codeFournisseurLigneNetAPayer() throws Exception {
        UUID id = piece("-F", FixtureAchat.FACTURE, null);

        assertEssentiel(fiche(id), "-F");
    }

    // R4 : avoir → code, fournisseur, une ligne, « Net à payer » et sa valeur.
    @Test
    void r4_avoir_codeFournisseurLigneNetAPayer() throws Exception {
        UUID id = piece("-AV", FixtureAchat.AVOIR, null);

        assertEssentiel(fiche(id), "-AV");
    }

    // R4 : pièce à payer → code, fournisseur, une ligne, « Net à payer » et sa valeur.
    @Test
    void r4_pieceAPayer_codeFournisseurLigneNetAPayer() throws Exception {
        UUID id = piece("-AP", FixtureAchat.DOCUMENT_A_REGLER, fixture.lot("LOTAP-" + jeton, projet));

        assertEssentiel(fiche(id), "-AP");
    }

    // ------------------------------------------------------------------ R4.5 pied long / pied court de la facture

    // R4.5 : facture avec lot → bloc complet, « Retenue de garantie » présent.
    @Test
    void r4_factureAvecLot_retenueDeGarantiePresente() throws Exception {
        UUID id = piece("-FL", FixtureAchat.FACTURE, fixture.lot("LOT-" + jeton, projet));
        fixture.poser(id, "WarrantyAmount", new BigDecimal("60"));

        assertThat(fiche(id)).contains(compact(RETENUE_GARANTIE), compact(NET_A_PAYER));
    }

    // R4.5 : facture sans lot → bloc court, « Retenue de garantie » absent, « Net à payer » présent.
    @Test
    void r4_factureSansLot_retenueDeGarantieAbsente() throws Exception {
        UUID id = piece("-FS", FixtureAchat.FACTURE, null);

        assertThat(fiche(id)).contains(compact(NET_A_PAYER)).doesNotContain(compact(RETENUE_GARANTIE));
    }

    // ------------------------------------------------------------------ R4.6 règlements

    // R4.6 : facture dont le BC a une pièce à payer d'avance réglée → « <description> (avance B.C.) » ; le règlement
    // propre n'a pas le suffixe ; « Reste à régler » présent.
    @Test
    void r4_factureAvecAvanceDuBc_libelleAvanceBc_resteARegler() throws Exception {
        UUID facture = piece("-FB", FixtureAchat.FACTURE, null);
        UUID type = fixture.typeReglement("VIR-" + jeton);
        UUID propre = fixture.reglement(new ReglementPointe("RG1-" + jeton, new BigDecimal("300"), new BigDecimal("300"),
                FixtureAchat.EN_COURS, LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 12), null), type);
        fixture.poserSur(STL_SETTLEMENT, propre, DESCRIPTION, "Virement propre " + jeton);
        fixture.ligneReglement(propre, facture, new BigDecimal("300"));
        UUID bc = fixture.piece(Piece.facture(code("-BC"), DATE_PIECE, fournisseur, nom, societe, projet,
                new BigDecimal("20000")).nature(FixtureAchat.BON_COMMANDE));
        fixture.poser(facture, "BuyOrderId", bc);
        UUID avance = fixture.piece(Piece.facture(code("-AVC"), DATE_PIECE, fournisseur, nom, societe, projet,
                new BigDecimal("1800")).nature(FixtureAchat.DOCUMENT_A_REGLER));
        fixture.poser(avance, "BuyOrderId", bc);
        fixture.poser(avance, "ReferenceType", FixtureAchat.AVANCE_COMMANDE);
        UUID reglementAvance = fixture.reglement(new ReglementPointe("RG2-" + jeton, new BigDecimal("1800"),
                new BigDecimal("1800"), FixtureAchat.EN_COURS, LocalDate.of(2026, 4, 1), null,
                LocalDate.of(2026, 4, 20)), type);
        fixture.poserSur(STL_SETTLEMENT, reglementAvance, DESCRIPTION, "Avance chantier " + jeton);
        fixture.ligneReglement(reglementAvance, avance, new BigDecimal("1700"));

        String texte = fiche(facture);

        assertThat(texte).contains(compact("Avance chantier " + jeton + " (avance B.C.)"),
                        compact("Virement propre " + jeton), compact(RESTE_A_REGLER))
                .doesNotContain(compact("Virement propre " + jeton + " (avance B.C.)"));
    }

    // R4.6 : pièce à payer, Reste à régler = Net à payer − affectations (1 187,35 − 700 = 487,35).
    @Test
    void r4_pieceAPayer_resteARegler_netMoinsAffectations() throws Exception {
        UUID id = piece("-AR", FixtureAchat.DOCUMENT_A_REGLER, fixture.lot("LOTAR-" + jeton, projet));
        UUID type = fixture.typeReglement("VIA-" + jeton);
        UUID reglement = fixture.reglement(id, "RGA-" + jeton, new BigDecimal("700"), FixtureAchat.EN_COURS,
                LocalDate.of(2026, 5, 10), type);
        fixture.poserSur(STL_SETTLEMENT, reglement, DESCRIPTION, "Reglement piece " + jeton);

        String texte = fiche(id);

        assertThat(texte).contains(compact("Reglement piece " + jeton), "700,00", compact(RESTE_A_REGLER), "487,35");
    }

    // R4.6 : avoir, Reste à régler = Net à payer − affectations (1 187,35 − 200 = 987,35).
    @Test
    void r4_avoir_resteARegler_netMoinsAffectations() throws Exception {
        UUID id = piece("-AVR", FixtureAchat.AVOIR, null);
        UUID type = fixture.typeReglement("VIV-" + jeton);
        fixture.reglement(id, "RGV-" + jeton, new BigDecimal("200"), FixtureAchat.EN_COURS, LocalDate.of(2026, 5, 10),
                type);

        String texte = fiche(id);

        assertThat(texte).contains(compact(RESTE_A_REGLER), "987,35");
    }

    // ------------------------------------------------------------------ R3 virement = paiement-approuve.pdf

    // R3 : « virement » délègue au rendu Paiement approuvé → même texte (horodatage du pied mis à part).
    @Test
    void r3_virement_memeTexteQuePaiementApprouve() throws Exception {
        UUID id = piece("-VR", FixtureAchat.FACTURE, fixture.lot("LOTVR-" + jeton, projet));

        String virement = compact(texte(IMPRESSION, id, "virement")).replaceAll(HORODATAGE, "");
        String paiementApprouve = compact(texte(PAIEMENT_APPROUVE, id)).replaceAll(HORODATAGE, "");

        assertThat(virement).isNotEmpty().contains(compact(code("-VR"))).isEqualTo(paiementApprouve);
    }
}
