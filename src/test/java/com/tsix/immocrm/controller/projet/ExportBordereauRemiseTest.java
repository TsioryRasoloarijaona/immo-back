package com.tsix.immocrm.controller.projet;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.controller.projet.BordereauExcelSupport.Fichier;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.Ligne;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.COL_CODE;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.COL_REMISE;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.TYPE_DEFINITIF;
import static com.tsix.immocrm.controller.projet.BordereauExcelSupport.TYPE_ESTIMATIF;
import static com.tsix.immocrm.controller.projet.BordereauxEcritureSupport.DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.GROUPES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_ESTIMATIF;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;

/** R2 de FEATURE-ld3-petits-ecarts.md : la colonne Remise de l'export Excel du bordereau vaut 0 (cellule numérique). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ExportBordereauRemiseTest {

    private static final String XLSX = "xlsx";
    private static final List<String> CODES = List.of("G1", "G2", "L3");
    private static final List<String> COMPARES = List.of("$.lignes", "$.groupes", "$.totaux");

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureBordereauxEcriture b;

    private BordereauxEcritureSupport appels;
    private BordereauExcelSupport excel;
    private String jeton;
    private UUID projet;
    private UUID statutOuvert;
    private UUID categorie;
    private RequestPostProcessor admin;

    /** Cellule Remise d'une ligne d'article : type et valeur numérique (null si la cellule n'est pas numérique). */
    private record Remise(CellType type, Double valeur) {
    }

    @BeforeEach
    void setUp() {
        appels = new BordereauxEcritureSupport(mockMvc);
        excel = new BordereauExcelSupport(mockMvc);
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        b.tableVentilation();
        projet = parite.projet("RMP-" + jeton, parite.entiteJuridique("RME-" + jeton));
        statutOuvert = parite.statut(ENTREPRENEURS, "RMO-" + jeton);
        b.ouvrirEstimatif(statutOuvert);
        categorie = b.categorie("RMC-" + jeton);
        admin = connecte(parite.administrateur("lot.rm." + jeton, projet), "Administrateur");
    }

    private UUID lot(String code) {
        UUID lot = parite.lot(projet, code + "-" + jeton, ENTREPRENEURS, statutOuvert);
        b.defauts(lot, "0.2", categorie);
        return lot;
    }

    /** Lignes G1, G2 dans un groupe G, et L3 hors groupe ; {@code tableGroupes} null = pas de groupe. */
    private void remplir(String tableGroupes, String tableLignes, UUID lot) {
        UUID g = tableGroupes == null ? null : b.groupe(tableGroupes, lot, null, 1, "G", false);
        b.ligne(tableLignes, new Ligne(lot, g, 1, "G1", "2", "100", categorie, false));
        b.ligne(tableLignes, new Ligne(lot, g, 2, "G2", "3", "12.5", categorie, false));
        b.ligne(tableLignes, new Ligne(lot, null, 3, "L3", "1", "40", categorie, false));
    }

    /** Code de ligne → cellule Remise, pour les lignes d'article {@link #CODES} de la première feuille. */
    private static Map<String, Remise> remises(byte[] octets) throws IOException {
        Map<String, Remise> parCode = new LinkedHashMap<>();
        try (Workbook classeur = new XSSFWorkbook(new ByteArrayInputStream(octets))) {
            Sheet feuille = classeur.getSheetAt(0);
            for (Row r : feuille) {
                Cell code = r.getCell(COL_CODE);
                if (code != null && code.getCellType() == CellType.STRING && CODES.contains(code.getStringCellValue())) {
                    parCode.put(code.getStringCellValue(), remise(r.getCell(COL_REMISE)));
                }
            }
        }
        return parCode;
    }

    private static Remise remise(Cell c) {
        if (c == null) {
            return new Remise(CellType.BLANK, null);
        }
        return c.getCellType() == CellType.NUMERIC
                ? new Remise(CellType.NUMERIC, c.getNumericCellValue())
                : new Remise(c.getCellType(), null);
    }

    private void verifierRemisesAZero(String type, Fichier f) throws IOException {
        Map<String, Remise> parCode = f.statut() == 200 ? remises(f.octets()) : Map.of();
        Remise zero = new Remise(CellType.NUMERIC, 0.0);

        SoftAssertions s = new SoftAssertions();
        s.assertThat(f.statut()).as(f.corps()).isEqualTo(200);
        s.assertThat(parCode).as(type).containsOnlyKeys(CODES)
                .containsEntry("G1", zero).containsEntry("G2", zero).containsEntry("L3", zero);
        s.assertAll();
    }

    // R2 : bordereau définitif, lignes dans un groupe et hors groupe.
    @Test
    void r2_exportDefinitif_chaqueLigne_remiseNumeriqueZero() throws Exception {
        UUID lot = lot("R2D");
        remplir(GROUPES_DEFINITIF, LIGNES_DEFINITIF, lot);

        Fichier f = excel.exporter(admin, lot, TYPE_DEFINITIF, XLSX);

        verifierRemisesAZero(TYPE_DEFINITIF, f);
    }

    // R2 : bordereau estimatif.
    @Test
    void r2_exportEstimatif_chaqueLigne_remiseNumeriqueZero() throws Exception {
        UUID lot = lot("R2E");
        remplir(null, LIGNES_ESTIMATIF, lot);

        Fichier f = excel.exporter(admin, lot, TYPE_ESTIMATIF, XLSX);

        verifierRemisesAZero(TYPE_ESTIMATIF, f);
    }

    // R2 : le fichier exporté (Remise = 0) se ré-importe sans rien changer au bordereau.
    @Test
    void r2_allerRetour_exportImport_bordereauInchange() throws Exception {
        UUID lot = lot("R2A");
        remplir(GROUPES_DEFINITIF, LIGNES_DEFINITIF, lot);
        Reponse avant = appels.lire(admin, lot, DEFINITIF);

        Fichier f = excel.exporter(admin, lot, TYPE_DEFINITIF, XLSX);
        Reponse imp = excel.importer(admin, lot, TYPE_DEFINITIF, f.octets());
        Reponse apres = appels.lire(admin, lot, DEFINITIF);

        SoftAssertions s = new SoftAssertions();
        s.assertThat(f.statut()).as(f.corps()).isEqualTo(200);
        s.assertThat(imp.statut()).as(imp.corps()).isEqualTo(200);
        s.assertThat(avant.ids("$.lignes[*].id")).hasSize(3);
        COMPARES.forEach(c -> s.assertThat((Object) JsonPath.read(apres.corps(), c)).as(c)
                .isEqualTo(JsonPath.read(avant.corps(), c)));
        s.assertAll();
    }
}
