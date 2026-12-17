package com.tsix.immocrm.controller.tresorerie;

import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDecaissements;
import com.tsix.immocrm.fixtures.FixtureTresorerie;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Cadre;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Reglement;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import static com.tsix.immocrm.controller.tresorerie.AppelsTresorerie.DECAISSEMENTS;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Rendus des impressions d'un décaissement — FEATURE-imp2-impression-reglements.md R4 (« Vérification »). Texte du PDF
 * comparé sans blancs ({@code compact}). Unités « dirham » / « centime » en dur (décision manager 1).
 * <pre>
 *   RA : 1 200, compte bancaire RIB 011 780 0001234567890 12 ; lignes 150 → F1 (DocRef REF-…-F1), 250 → F2 (DocRef NULL)
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDecaissementPdfTest {

    private static final String IMPRESSION = DECAISSEMENTS + "/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = "Yes.Stl.Front.Debit.SettlementList.toolPrint";
    private static final String STL_ACCOUNT = "StlAccount";
    private static final String FICHE = "fiche";
    private static final String PIECE_REGLEMENT = "piece-reglement";
    private static final String RECU = "recu";
    private static final String PROPOSITION = "proposition";
    private static final String CRAS = "cras";
    private static final String STL_SETTLEMENT = "StlSettlement";
    private static final String CFG_TIER = "CfgTier";
    private static final String EDITE_LE = compact("Edité le");
    private static final String RIB = "011" + "780" + "0001234567890" + "12";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureTresorerie fixture;
    @Autowired private FixtureDecaissements decaissements;
    @Autowired private FixtureAchat achat;
    @Autowired private EntityManager em;

    private Cadre c;
    private UUID ra;
    private String codeRa;
    private String codeF1;
    private String codeF2;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("IMP");
        codeF1 = c.code("-F1");
        codeF2 = c.code("-F2");
        UUID f1 = fixture.piece(codeF1, c.societe(), c.projet(), c.fournisseur(), c.fournisseurNom(), c.modulePrj(),
                "1000");
        UUID f2 = fixture.piece(codeF2, c.societe(), c.projet(), c.fournisseur(), c.fournisseurNom(), c.modulePrj(),
                "1000");
        em.flush();
        em.createNativeQuery("UPDATE BuyDocument SET DocRef = NULL WHERE PKey = :id").setParameter("id", f2)
                .executeUpdate();

        UUID compte = decaissements.compteBancaire("CPT-" + c.jeton(), c.societe(), achat.devise("D" + c.jeton()));
        achat.poserSur(STL_ACCOUNT, compte, "BankCode", "011");
        achat.poserSur(STL_ACCOUNT, compte, "AgencyCode", "780");
        achat.poserSur(STL_ACCOUNT, compte, "AccountNumber", "0001234567890");
        achat.poserSur(STL_ACCOUNT, compte, "AccountKey", "12");
        achat.poserSur(STL_ACCOUNT, compte, "CurrencyCode", "MAD");

        codeRa = "26/" + c.jeton() + "-RA";
        ra = fixture.reglement(Reglement.debit(codeRa, c, "1200"));
        achat.poserSur("StlSettlement", ra, "StlAccountId", compte);
        fixture.ligne(ra, f1, "150");
        fixture.ligne(ra, f2, "250");
        em.clear();

        complet = connecte(fixture.compte(c, "IMPC", FixtureTresorerie.DROIT_DECAISSEMENTS, DROIT_IMPRESSION),
                FixtureTresorerie.ROLE);
    }

    private String texte(String code) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, ra, code).with(complet)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    // R4.1 fiche : référence, tiers, « AFFECTATIONS », affectations et montants, « Montant affecté » = Σ 400,00,
    // « Reste à affecter », pied « Edité le ».
    @Test
    void r4_1_fiche_reference_tiers_affectations_montantAffecte_resteAAffecter_editeLe() throws Exception {
        String texte = texte(FICHE);

        assertThat(texte).contains(compact(codeRa), compact(c.fournisseurNom()), "AFFECTATIONS", "150,00", "250,00",
                compact("Montant affecté"), "400,00", compact("Reste à affecter"), EDITE_LE);
    }

    // R4.2 piece-reglement : montant en lettres (1 200 → « mille deux cents dirhams ») et RIB concaténé
    // BankCode + AgencyCode + AccountNumber + AccountKey.
    @Test
    void r4_2_pieceReglement_montantEnLettres_ribConcatene() throws Exception {
        String texte = texte(PIECE_REGLEMENT);

        assertThat(texte).contains(compact("mille deux cents dirhams"), RIB);
    }

    // R4.3 recu : « RECU N° », « Fournisseur : », tiers en majuscules, montant en lettres en majuscules,
    // « Service Comptabilité ».
    @Test
    void r4_3_recu_titre_fournisseurMajuscules_montantEnLettresMajuscules_signatures() throws Exception {
        String texte = texte(RECU);

        assertThat(texte).contains(compact("RECU N°"), compact("Fournisseur :"),
                compact(c.fournisseurNom().toUpperCase(Locale.ROOT)), compact("MILLE DEUX CENTS DIRHAMS"),
                compact("Service Comptabilité"));
    }

    // R4.4 proposition : titre corrigé, « MONTANT NET », N° de facture = DocRef (F1), sinon Code (F2, DocRef NULL).
    @Test
    void r4_4_proposition_titre_montantNet_numeroDocRefSinonCode() throws Exception {
        String texte = texte(PROPOSITION);

        assertThat(texte).contains(compact("PROPOSITION DE PAIEMENT"), compact("MONTANT NET"), compact("REF-" + codeF1),
                compact(codeF2));
    }

    // R4 : pied « Edité le » sur fiche seulement — absent de piece-reglement, recu, proposition.
    @Test
    void r4_editeLe_absentHorsFiche() throws Exception {
        String piece = texte(PIECE_REGLEMENT);
        String recu = texte(RECU);
        String proposition = texte(PROPOSITION);

        assertAll(
                () -> assertThat(piece).isNotEmpty().doesNotContain(EDITE_LE),
                () -> assertThat(recu).isNotEmpty().doesNotContain(EDITE_LE),
                () -> assertThat(proposition).isNotEmpty().doesNotContain(EDITE_LE));
    }

    // ------------------------------------------------------------------ FEATURE-imp2bis-cras.md R4 (cras)

    /** Retenue du spec IMP-2 bis R4 sur RA, matricules de l'entité et du tiers, forme sociale du tiers. */
    private void retenue(boolean personnePhysique) {
        achat.poserSur(STL_SETTLEMENT, ra, "AmountBase", new BigDecimal("1000"));
        achat.poserSur(STL_SETTLEMENT, ra, "RsRatio", new BigDecimal("0.1"));
        achat.poserSur(STL_SETTLEMENT, ra, "AmountRS", new BigDecimal("100"));
        achat.poserSur(STL_SETTLEMENT, ra, "Amount", new BigDecimal("900"));
        achat.poserSur(STL_SETTLEMENT, ra, "RSSheetCode", "RS-001");
        achat.poserSur("CfgCompany", c.societe(), "FiscalNumber", matriculeSociete());
        UUID forme = UUID.randomUUID();
        em.createNativeQuery("INSERT INTO AdmSocialForm (PKey, Code, Description, IsPerson) VALUES (:id, :code, :code, :p)")
                .setParameter("id", forme).setParameter("code", "FS-" + c.jeton()).setParameter("p", personnePhysique)
                .executeUpdate();
        achat.poserSur(CFG_TIER, c.fournisseur(), "AdmSocialFormId", forme);
        achat.poserSur(CFG_TIER, c.fournisseur(), "FiscalCode", matriculeTiers());
        achat.poserSur(CFG_TIER, c.fournisseur(), "IDNumber", cinTiers());
        em.clear();
    }

    private String matriculeSociete() {
        return "MFS-" + c.jeton();
    }

    private String matriculeTiers() {
        return "MFT-" + c.jeton();
    }

    private String cinTiers() {
        return "IDN-" + c.jeton();
    }

    // IMP-2 bis R4 : titre, « N° RS-001 », « 10,00 % », montants brut / retenue / net, « TOTAL GENERAL », matricule
    // fiscal de l'entité, raison sociale du tiers.
    @Test
    void crasR4_avecRetenue_numero_taux_montants_totalGeneral_matriculeEntite_tiers() throws Exception {
        retenue(false);

        String texte = texte(CRAS);

        assertThat(texte).contains(compact("CERTIFICAT DE RETENUE"), compact("N° RS-001"), compact("10,00 %"),
                compact("1 000,00"), "100,00", "900,00", compact("TOTAL GENERAL"), compact(matriculeSociete()),
                compact(c.fournisseurNom()));
    }

    // IMP-2 bis R4 : tiers personne physique (AdmSocialForm.IsPerson) → « N° CIN » + IDNumber, pas son FiscalCode.
    @Test
    void crasR4_tiersPersonnePhysique_numeroCin_idNumber() throws Exception {
        retenue(true);

        String texte = texte(CRAS);

        assertThat(texte).contains(compact("N° CIN"), compact(cinTiers())).doesNotContain(compact(matriculeTiers()));
    }

    // IMP-2 bis R4 : tiers société → « Matricule fiscal » + FiscalCode, ni « N° CIN » ni IDNumber.
    @Test
    void crasR4_tiersSociete_matriculeFiscal_fiscalCode() throws Exception {
        retenue(false);

        String texte = texte(CRAS);

        assertThat(texte).contains(compact("Matricule fiscal"), compact(matriculeTiers()))
                .doesNotContain(compact("N° CIN"), compact(cinTiers()));
    }

    // IMP-2 bis R4 : règlement sans retenue (RsRatio, AmountRS, RSSheetCode NULL) → 200, taux « 0,00 % », sans erreur.
    @Test
    void crasR4_sansRetenue_colonnesNulles_200_zero() throws Exception {
        String texte = texte(CRAS);

        assertThat(texte).contains(compact("CERTIFICAT DE RETENUE"), compact("0,00 %"));
    }
}
