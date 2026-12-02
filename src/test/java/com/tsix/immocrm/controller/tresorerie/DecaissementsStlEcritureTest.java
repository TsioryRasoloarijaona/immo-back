package com.tsix.immocrm.controller.tresorerie;

import com.tsix.immocrm.controller.tresorerie.AppelsTresorerie.Reponse;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureDecaissements;
import com.tsix.immocrm.fixtures.FixtureDecaissements.Saisie;
import com.tsix.immocrm.fixtures.FixtureTresorerie;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Reglement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.tresorerie.AppelsSaisieDecaissement.corps;
import static com.tsix.immocrm.controller.tresorerie.AppelsSaisieDecaissement.detail;
import static com.tsix.immocrm.controller.tresorerie.AppelsSaisieDecaissement.ligne;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.assertj.core.api.Assertions.assertThat;

/** FEATURE-n3bis-b2b-stl.md 2e revue : chemins d'écriture STL (dépassement, PUT croisé, périmètre, crédits). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DecaissementsStlEcritureTest {

    private static final String STL = "STL";
    private static final String MODULE = "module";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureDecaissements fixture;
    @Autowired private FixtureTresorerie tresorerie;
    @Autowired private FixtureAchat achat;

    private AppelsSaisieDecaissement appels;
    private Saisie s;
    private UUID moduleStl;
    private RequestPostProcessor qui;
    private UUID pieceStl;

    @BeforeEach
    void setUp() {
        appels = new AppelsSaisieDecaissement(mockMvc);
        s = fixture.saisie("DSTW");
        moduleStl = achat.module(STL);
        qui = connecte(fixture.compte(s, "DSTWA", FixtureDecaissements.DROIT_LIRE, FixtureDecaissements.DROIT_NOUVEAU,
                FixtureDecaissements.DROIT_SUPPRIMER), FixtureTresorerie.ROLE);
        pieceStl = fixture.piece(s, "-FSTW", s.c().projet(), s.c().fournisseur(), moduleStl, "1000");
    }

    private Map<String, Object> corpsStl(String suffixe, String montant, UUID piece) {
        Map<String, Object> corps = corps(s, s.code(suffixe), montant, List.of(ligne(piece, montant)));
        corps.put(MODULE, STL);
        return corps;
    }

    @Test
    void creerStl_ligneAuDelaDuResteDeLaPieceStl_400() throws Exception {
        UUID existant = tresorerie.reglement(Reglement.debit(s.code("-RX"), s.c(), "400").module(moduleStl));
        tresorerie.ligne(existant, pieceStl, "400");

        Reponse r = appels.creer(qui, corpsStl("-OV", "700", pieceStl));

        assertThat(r.statut()).as(r.corps()).isEqualTo(400);
        appels.creerOk(qui, corpsStl("-OK", "600", pieceStl));
    }

    @Test
    void modifierStl_ligneSurPieceBuy_400_moduleDuReglement() throws Exception {
        UUID id = appels.creerOk(qui, corpsStl("-PU", "300", pieceStl));
        UUID pieceBuy = fixture.piece(s, "-FBW", s.c().projet(), s.c().fournisseur(), s.c().moduleBuy(), "1000");
        Map<String, Object> corps = corps(s, s.code("-PU"), "300", List.of(ligne(pieceBuy, "300")));
        corps.put(MODULE, "BUY");

        Reponse r = appels.modifier(qui, id, corps);

        assertThat(r.statut()).as(r.corps()).isEqualTo(400);
        assertThat(detail(r)).contains("module du règlement");
    }

    @Test
    void ecrituresSurDecaissementStlDUneSocieteNonHabilitee_404() throws Exception {
        UUID autre = tresorerie.reglement(Reglement.debit(s.code("-WAS"), s.c(), "100").module(moduleStl)
                .societe(s.autreSociete()));

        Reponse put = appels.modifier(qui, autre, corpsStl("-WAS", "100", pieceStl));
        Reponse del = appels.supprimer(qui, autre);
        Reponse pp = appels.attribuer(qui, autre, "code-feuille-paiement");
        Reponse copie = appels.lire(qui, AppelsSaisieDecaissement.DECAISSEMENTS + "/" + autre + "/copie");

        assertThat(List.of(put.statut(), del.statut(), pp.statut(), copie.statut())).containsOnly(404);
    }

    @Test
    void creditStl_ficheEtSuppression_404() throws Exception {
        Reglement d = Reglement.debit(s.code("-WC"), s.c(), "100").module(moduleStl);
        UUID credit = tresorerie.reglement(new Reglement(d.code(), d.societe(), d.module(), d.tiers(), d.type(),
                d.statut(), true, d.montant(), d.base(), d.piece(), d.echeance(), null, "1", 1));

        Reponse fiche = appels.lire(qui, AppelsSaisieDecaissement.DECAISSEMENTS + "/" + credit);
        Reponse del = appels.supprimer(qui, credit);

        assertThat(List.of(fiche.statut(), del.statut())).containsOnly(404);
    }
}
