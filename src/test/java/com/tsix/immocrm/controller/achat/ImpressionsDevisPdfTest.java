package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureAchat.LigneAchat;
import com.tsix.immocrm.fixtures.FixtureAchat.Piece;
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
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Texte des deux états d'un devis d'achat — FEATURE-imp5a-impression-devis.md « Tests d'acceptation » (texte PDF,
 * montants relus) et décisions 5 (« Ce devis a été sélectionné ») et 6 (champs vides). Texte comparé sans blancs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDevisPdfTest {

    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_DEVIS = "Yes.Buy.Front.Quote.QuoteList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String FICHE = "fiche";
    private static final String GROUPEE = "fiche-lignes-groupees";
    private static final String SELECTIONNE = "Ce devis a été sélectionné";
    private static final String UNITE = "M3";
    private static final String IS_SELECTED = "IsSelected";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;
    private UUID devis;

    /** Devis avec une ligne « Beton » (L1, 4 × 250, TVA 20 %). */
    @BeforeEach
    void setUp() {
        c = fixture.cadre("IDP");
        compte = fixture.compteHabilite(c, "IDP", ROLE, DROIT_DEVIS, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
        devis = piece("-DV");
        fixture.ligne(devis, 1, beton(), UNITE, new BigDecimal("4"), new BigDecimal("250"), new BigDecimal("0.2"));
    }

    private String code(String suffixe) {
        return "26/" + c.jeton() + suffixe;
    }

    private String beton() {
        return "Beton " + c.jeton();
    }

    private UUID piece(String suffixe) {
        return fixture.piece(Piece.facture(code(suffixe), LocalDate.of(2026, 5, 4), c.fournisseur(), c.fournisseurNom(),
                c.societe(), c.projet(), new BigDecimal("1200")).nature(FixtureAchat.DEVIS));
    }

    private String texte(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(connecte(compte, ROLE))).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    // ------------------------------------------------------------------ FICHE

    // Texte FICHE : code, fournisseur, Quantité, Rem., Total TTC, Timbre fiscal, Net à payer.
    @Test
    void fiche_codeFournisseurQuantiteRemiseTotalTtcTimbreNetAPayer() throws Exception {
        String texte = texte(devis, FICHE);

        assertThat(texte).contains(compact(code("-DV")), compact(c.fournisseurNom()), compact(beton()),
                compact("Quantité"), compact("Rem."), compact("Total TTC"), compact("Timbre fiscal"),
                compact("Net à payer"));
    }

    // Texte FICHE : ni Livraison, ni Etat, ni Bon de commande, ni Signature, ni Retenue (même avec lot et garantie).
    @Test
    void fiche_sansLivraisonEtatBonDeCommandeSignatureRetenue() throws Exception {
        fixture.poser(devis, "PrjMarketId", fixture.lot("LOT-" + c.jeton(), c.projet()));
        fixture.poser(devis, "WarrantyAmount", new BigDecimal("60"));

        String texte = texte(devis, FICHE);

        assertThat(texte).contains(compact(code("-DV")))
                .doesNotContain("Livraison", "Etat", compact("Bon de commande"), "Signature", "Retenue");
    }

    // ------------------------------------------------------------------ FICHE AVEC LIGNES GROUPEES

    // Texte GROUPEE : Forfait HT, Timbre fiscal, Notes (bande Notes 2) ; pas de colonne Quantité.
    @Test
    void groupee_forfaitTimbreNotes_sansQuantite() throws Exception {
        fixture.poser(devis, "Notes2", "Seconde note " + c.jeton());

        String texte = texte(devis, GROUPEE);

        assertThat(texte).contains(compact(code("-DV")), compact(beton()), compact("Forfait HT"),
                        compact("Timbre fiscal"), "Notes", compact("Seconde note " + c.jeton()))
                .doesNotContain(compact("Quantité"));
    }

    // ------------------------------------------------------------------ décision 5 : « Ce devis a été sélectionné »

    // Décision 5 : Text38 des deux modèles, <Conditions> « BuyDocument.IsSelected,EqualTo,false » → composant désactivé.
    // Donc la mention est imprimée pour IsSelected = 1 et absente pour IsSelected = 0, sur la FICHE.
    @Test
    void decision5_fiche_mentionSelectionne_siIsSelected() throws Exception {
        UUID nonRetenu = piece("-DVN");
        fixture.poser(devis, IS_SELECTED, true);
        fixture.poser(nonRetenu, IS_SELECTED, false);

        String retenu = texte(devis, FICHE);
        String pasRetenu = texte(nonRetenu, FICHE);

        assertAll(
                () -> assertThat(retenu).contains(compact(code("-DV")), compact(SELECTIONNE)),
                () -> assertThat(pasRetenu).contains(compact(code("-DVN"))).doesNotContain(compact("sélectionné")));
    }

    // Décision 5 : même condition sur la GROUPEE (même Text38, même <Conditions>).
    @Test
    void decision5_groupee_mentionSelectionne_siIsSelected() throws Exception {
        UUID nonRetenu = piece("-DVN");
        fixture.poser(devis, IS_SELECTED, true);
        fixture.poser(nonRetenu, IS_SELECTED, false);

        String retenu = texte(devis, GROUPEE);
        String pasRetenu = texte(nonRetenu, GROUPEE);

        assertAll(
                () -> assertThat(retenu).contains(compact(code("-DV")), compact(SELECTIONNE)),
                () -> assertThat(pasRetenu).contains(compact(code("-DVN"))).doesNotContain(compact("sélectionné")));
    }

    // ------------------------------------------------------------------ montants relus, pas recalculés

    /** A : 10 × 100 HT, remise 10 %, TVA 20 % (HT 900) ; B : 5 × 50, TVA 7 % (HT 250, TTC 267,50) ; pied stocké ≠ Σ lignes. */
    private UUID devisDeuxLignes() {
        UUID id = piece("-DVM");
        fixture.ligne(id, new LigneAchat(1, "LA", "Ligne A " + c.jeton(), UNITE, BigDecimal.TEN, new BigDecimal("100"),
                new BigDecimal("0.2"), new BigDecimal("0.1"), BigDecimal.ZERO, new BigDecimal("108")));
        fixture.ligne(id, new LigneAchat(2, "LB", "Ligne B " + c.jeton(), UNITE, new BigDecimal("5"), new BigDecimal("50"),
                new BigDecimal("0.07"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("53.5")));
        fixture.montants(id, "2000", "2400", "2390");
        return id;
    }

    // Montants FICHE : lignes = TotalHT de ligne (remise appliquée), TTC de B ; récap TVA 7 % avant 20 % ; pied = colonnes stockées.
    @Test
    void montants_fiche_lignesRecapCroissantPiedStocke() throws Exception {
        String texte = texte(devisDeuxLignes(), FICHE);

        assertAll(
                () -> assertThat(texte).contains("900,00", "250,00", "267,50", "17,50", "180,00",
                        "2000,00", "2400,00", "2390,00"),
                () -> assertThat(texte).doesNotContain("1150,00", "1000,00"),
                () -> assertThat(texte.lastIndexOf("17,50")).as("récap 7 % avant 20 %")
                        .isLessThan(texte.lastIndexOf("180,00")));
    }

    // Montants GROUPEE : Forfait HT = Total HT de ligne (900 et 250), pied stocké (Net à payer 2390), jamais Σ lignes.
    @Test
    void montants_groupee_totalLigneEtPiedStocke() throws Exception {
        String texte = texte(devisDeuxLignes(), GROUPEE);

        assertThat(texte).contains("900,00", "250,00", "2000,00", "2390,00").doesNotContain("1150,00");
    }

    // ------------------------------------------------------------------ champs vides

    // Décision 6 : personne à contacter, réf., dossier de groupement, notes, lot absents → « — », jamais « null ».
    @Test
    void decision6_champsVides_jamaisNull_surLesDeuxEtats() throws Exception {
        fixture.effacer(devis, "DocRef");

        String fiche = texte(devis, FICHE);
        String groupee = texte(devis, GROUPEE);

        assertAll(
                () -> assertThat(fiche).contains(compact(code("-DV"))).doesNotContainIgnoringCase("null"),
                () -> assertThat(groupee).contains(compact(code("-DV"))).doesNotContainIgnoringCase("null"));
    }
}
