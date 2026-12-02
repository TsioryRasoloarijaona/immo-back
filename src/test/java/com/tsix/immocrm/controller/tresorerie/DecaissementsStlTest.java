package com.tsix.immocrm.controller.tresorerie;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.Option;
import com.tsix.immocrm.controller.tresorerie.AppelsTresorerie.Reponse;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDecaissements;
import com.tsix.immocrm.fixtures.FixtureDecaissements.Saisie;
import com.tsix.immocrm.fixtures.FixtureTresorerie;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Reglement;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.tresorerie.AppelsSaisieDecaissement.corps;
import static com.tsix.immocrm.controller.tresorerie.AppelsSaisieDecaissement.detail;
import static com.tsix.immocrm.controller.tresorerie.AppelsSaisieDecaissement.ligne;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * FEATURE-n3bis-b2b-stl.md §5 : le module STL (Trésorerie) traité exactement comme BUY — proposition (S-a), refus de
 * module croisé (S-b), périmètre (S-c), liste {@code module=STL} (S-e), copie (S-f). Chaque refus a son témoin 2xx STL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DecaissementsStlTest {

    private static final String STL = "STL";
    private static final String MODULE_JSON = "$.module";
    private static final String MSG_MODULE = "module du règlement";
    private static final Configuration TOLERANTE =
            Configuration.defaultConfiguration().addOptions(Option.DEFAULT_PATH_LEAF_TO_NULL);

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDecaissements fixture;
    @Autowired private FixtureTresorerie tresorerie;
    @Autowired private FixtureAchat achat;

    private AppelsSaisieDecaissement appels;
    private AppelsTresorerie lecture;
    private Saisie s;
    private UUID moduleStl;
    private RequestPostProcessor qui;
    private UUID pieceStl;

    @BeforeEach
    void setUp() {
        appels = new AppelsSaisieDecaissement(mockMvc);
        lecture = new AppelsTresorerie(mockMvc);
        s = fixture.saisie("DSTL");
        moduleStl = achat.module(STL);
        qui = connecte(fixture.compte(s, "DSTLA", FixtureDecaissements.DROIT_LIRE, FixtureDecaissements.DROIT_NOUVEAU),
                FixtureTresorerie.ROLE);
        pieceStl = fixture.piece(s, "-FSTL", s.c().projet(), s.c().fournisseur(), moduleStl, "1000");
    }

    private Reponse proposition(UUID piece) throws Exception {
        return appels.lire(qui, AppelsSaisieDecaissement.DECAISSEMENTS + "/proposition", "pieceId", piece.toString());
    }

    private Reponse liste(String module) throws Exception {
        return lecture.ok(qui, AppelsTresorerie.DECAISSEMENTS, AppelsTresorerie.MODULE, module);
    }

    private UUID decaissementStl(String suffixe, String montant) {
        return tresorerie.reglement(Reglement.debit(s.code(suffixe), s.c(), montant).module(moduleStl));
    }

    private Map<String, Object> corpsStl(String suffixe, UUID piece) {
        Map<String, Object> corps = corps(s, s.code(suffixe), "300", List.of(ligne(piece, "300")));
        corps.put("module", STL);
        return corps;
    }

    private static Object champ(Reponse r, String chemin) {
        return JsonPath.using(TOLERANTE).parse(r.corps()).read(chemin);
    }

    private static BigDecimal montant(Reponse r, String chemin) {
        return new BigDecimal(String.valueOf(champ(r, chemin)));
    }

    // ------------------------------------------------------------------ S-a proposition d'une pièce STL

    @Test
    void sA_proposition_pieceStlValidee_200_moduleStl_uneLigneResteAPayer() throws Exception {
        UUID existant = decaissementStl("-RX", "400");
        tresorerie.ligne(existant, pieceStl, "400");

        Reponse r = proposition(pieceStl);

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        SoftAssertions soft = new SoftAssertions();
        soft.assertThat(champ(r, MODULE_JSON)).as("module de la pièce").isEqualTo(STL);
        soft.assertThat((List<?>) champ(r, "$.lignes")).as("une seule ligne").hasSize(1);
        soft.assertThat(champ(r, "$.lignes[0].pieceId")).isEqualTo(pieceStl.toString());
        soft.assertThat(montant(r, "$.lignes[0].montant")).as("reste 1000 − 400").isEqualByComparingTo("600");
        soft.assertThat(montant(r, "$.montant")).as("montant = reste").isEqualByComparingTo("600");
        soft.assertAll();
    }

    // ------------------------------------------------------------------ S-b module croisé refusé (R-a)

    @Test
    void sB_decaissementBuy_surPieceStl_400_messageModuleInchange() throws Exception {
        Map<String, Object> corps = corps(s, s.code("-RB"), "300", List.of(ligne(pieceStl, "300")));
        corps.put("module", AppelsTresorerie.BUY);

        Reponse r = appels.creer(qui, corps);

        assertThat(r.statut()).as(r.corps()).isEqualTo(400);
        assertThat(detail(r)).contains(MSG_MODULE);
        appels.creerOk(qui, corpsStl("-RBT", pieceStl));
    }

    @Test
    void sB_decaissementStl_surPieceBuy_400_messageModuleInchange() throws Exception {
        UUID pieceBuy = fixture.piece(s, "-FBUY", s.c().projet(), s.c().fournisseur(), s.c().moduleBuy(), "1000");

        Reponse r = appels.creer(qui, corpsStl("-RS", pieceBuy));

        assertThat(r.statut()).as(r.corps()).isEqualTo(400);
        assertThat(detail(r)).contains(MSG_MODULE);
        appels.creerOk(qui, corpsStl("-RST", pieceStl));
    }

    // ------------------------------------------------------------------ S-c périmètre

    @Test
    void sC_pieceStlDUnProjetHorsPerimetre_proposition404() throws Exception {
        UUID invisible = fixture.piece(s, "-FINV", s.c().projetNonHabilite(), s.c().fournisseur(), moduleStl, "1000");

        Reponse r = proposition(invisible);

        assertThat(r.statut()).as(r.corps()).isEqualTo(404);
        Reponse temoin = proposition(pieceStl);
        assertThat(temoin.statut()).as(temoin.corps()).isEqualTo(200);
    }

    @Test
    void sC_decaissementStlDUneSocieteNonHabilitee_ficheEt404_absentDeLaListe() throws Exception {
        UUID visible = decaissementStl("-RV", "100");
        UUID autre = tresorerie.reglement(Reglement.debit(s.code("-RAS"), s.c(), "100").module(moduleStl)
                .societe(s.autreSociete()));

        Reponse fiche = appels.lire(qui, AppelsSaisieDecaissement.DECAISSEMENTS + "/" + autre);
        List<String> ids = liste(STL).ids();

        assertThat(fiche.statut()).as(fiche.corps()).isEqualTo(404);
        assertThat(ids).contains(visible.toString()).doesNotContain(autre.toString());
        Reponse temoin = appels.fiche(qui, visible);
        assertThat(champ(temoin, "$.saisie.module")).as("fiche d'un décaissement STL").isEqualTo(STL);
    }

    // ------------------------------------------------------------------ S-e liste module=STL, PRJ/BUY inchangées

    @Test
    void sE_listeStl_neMontreQueLesDebitsStl() throws Exception {
        UUID debitStl = decaissementStl("-RD", "100");
        Reglement d = Reglement.debit(s.code("-RC"), s.c(), "100").module(moduleStl);
        UUID creditStl = tresorerie.reglement(new Reglement(d.code(), d.societe(), d.module(), d.tiers(), d.type(),
                d.statut(), true, d.montant(), d.base(), d.piece(), d.echeance(), null, "1", 1));
        UUID prj = tresorerie.reglement(Reglement.debit(s.code("-RP"), s.c(), "100"));
        UUID buy = tresorerie.reglement(Reglement.debit(s.code("-RBY"), s.c(), "100").module(s.c().moduleBuy()));

        List<String> ids = liste(STL).ids();
        Reponse fiche = appels.lire(qui, AppelsSaisieDecaissement.DECAISSEMENTS + "/" + debitStl);

        assertThat(ids).contains(debitStl.toString())
                .doesNotContain(creditStl.toString(), prj.toString(), buy.toString());
        assertThat(fiche.statut()).as(fiche.corps()).isEqualTo(200);
        assertThat(champ(fiche, "$.saisie.module")).as("fiche d'un décaissement STL").isEqualTo(STL);
    }

    @Test
    void sE_listesPrjEtBuy_neMontrentPasLesDecaissementsStl() throws Exception {
        UUID stl = decaissementStl("-RS2", "100");
        UUID prj = tresorerie.reglement(Reglement.debit(s.code("-RP2"), s.c(), "100"));
        UUID buy = tresorerie.reglement(Reglement.debit(s.code("-RB2"), s.c(), "100").module(s.c().moduleBuy()));

        List<String> idsPrj = liste(AppelsTresorerie.PRJ).ids();
        List<String> idsBuy = liste(AppelsTresorerie.BUY).ids();

        SoftAssertions soft = new SoftAssertions();
        soft.assertThat(idsPrj).as("liste PRJ").contains(prj.toString()).doesNotContain(stl.toString(), buy.toString());
        soft.assertThat(idsBuy).as("liste BUY").contains(buy.toString()).doesNotContain(stl.toString(), prj.toString());
        soft.assertAll();
    }

    // ------------------------------------------------------------------ S-f copie d'un décaissement STL

    @Test
    void sF_copie_decaissementStl_200_moduleStl_commeBuy() throws Exception {
        UUID id = decaissementStl("-RCP", "800");

        Reponse r = appels.lire(qui, AppelsSaisieDecaissement.DECAISSEMENTS + "/" + id + "/copie");

        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        SoftAssertions soft = new SoftAssertions();
        soft.assertThat(champ(r, MODULE_JSON)).as("module gardé").isEqualTo(STL);
        soft.assertThat(montant(r, "$.montant")).isEqualByComparingTo("800");
        soft.assertThat((String) champ(r, "$.reference")).as("référence vidée").isNullOrEmpty();
        soft.assertAll();
    }
}
