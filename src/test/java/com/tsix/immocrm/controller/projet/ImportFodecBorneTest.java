package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.Ligne;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.COL_FODEC;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.TYPE_DEFINITIF;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.article;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.avec;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.classeur;
import static com.tsix.immocrm.controller.projet.BordereauxEcritureSupport.detail;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static org.assertj.core.api.Assertions.assertThat;

/** FEATURE-ld2-bordereau-fodec.md R3 : FODEC importé (en %) borné à [0 ; 100] dans l'import Excel du bordereau du lot. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImportFodecBorneTest {

    private static final String K1 = "K1";
    private static final String FODEC_DE_CODE = "SELECT FODECRatio FROM PrjMarketLine WHERE PrjMarketId = ? AND Code = ?";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureBordereauxEcriture b;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;

    private BordereauExcelSupport excel;
    private String jeton;
    private UUID projet;
    private UUID statutOuvert;
    private UUID categorie;
    private RequestPostProcessor admin;

    @BeforeEach
    void setUp() {
        excel = new BordereauExcelSupport(mockMvc);
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        b.tableVentilation();
        projet = parite.projet("FBP-" + jeton, parite.entiteJuridique("FBE-" + jeton));
        statutOuvert = parite.statut(ENTREPRENEURS, "FBO-" + jeton);
        b.ouvrirEstimatif(statutOuvert);
        categorie = b.categorie("FBC-" + jeton);
        admin = connecte(parite.administrateur("lot.fb." + jeton, projet), "Administrateur");
    }

    /** Lot ouvert, TVA par défaut 20 %, avec une ligne définitive K1 (qté 1, PU 100, FODEC 0). */
    private UUID lotAvecK1(String code) {
        UUID lot = parite.lot(projet, code + "-" + jeton, ENTREPRENEURS, statutOuvert);
        b.defauts(lot, "0.2", categorie);
        b.ligne(LIGNES_DEFINITIF, new Ligne(lot, null, 1, K1, "1", "100", categorie, false));
        return lot;
    }

    /** FODEC des lignes K1 du lot, relu sans le cache de session (une écriture refusée n'y est pas vidée). */
    private List<BigDecimal> fodecApres(UUID lot) {
        em.clear();
        return jdbc.queryForList(FODEC_DE_CODE, BigDecimal.class, lot.toString(), K1);
    }

    // R3 : FODEC 150 % (> 100) → 400 nommant le code, rien d'écrit.
    @Test
    void r3_importBordereau_fodecSuperieurA100_400_detailNommeLeCode_rienNEstEcrit() throws Exception {
        UUID lot = lotAvecK1("FB1");

        Reponse r = excel.importer(admin, lot, TYPE_DEFINITIF, classeur(avec(article(K1, 1, 100), COL_FODEC, 150)));
        List<BigDecimal> fodec = fodecApres(lot);

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(r.statut()).as(r.corps()).isEqualTo(400);
            s.assertThat(detail(r)).contains(K1);
            s.assertThat(fodec).hasSize(1);
            s.assertThat(fodec).first().satisfies(v -> assertThat(v).isEqualByComparingTo("0"));
        });
    }

    // R3 : borne haute incluse, FODEC 100 % accepté et écrit en fraction (1).
    @Test
    void r3_importBordereau_fodecEgalA100_accepte() throws Exception {
        UUID lot = lotAvecK1("FB2");

        Reponse r = excel.importer(admin, lot, TYPE_DEFINITIF, classeur(avec(article(K1, 1, 100), COL_FODEC, 100)));
        List<Object> fodec = b.lignes(FODEC_DE_CODE, lot.toString(), K1).stream().map(l -> l.get("FODECRatio")).toList();

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(r.statut()).as(r.corps()).isEqualTo(200);
            s.assertThat(fodec).hasSize(1);
            s.assertThat(fodec).first().satisfies(v -> assertThat((BigDecimal) v).isEqualByComparingTo("1"));
        });
    }
}
