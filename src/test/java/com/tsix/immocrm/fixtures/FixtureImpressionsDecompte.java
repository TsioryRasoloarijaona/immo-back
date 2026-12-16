package com.tsix.immocrm.fixtures;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureProjetLots.A_PAYER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;

/**
 * Décompte à imprimer (FEATURE-imp3-impression-decomptes.md). Lot à TVA 20 %, deux chapitres imbriqués, une ligne sans
 * chapitre ; décompte n° 1 (1er mars 2026), quantités antérieures nulles. Parents avant enfants (FK de la CI).
 * <pre>
 *   G1 « Chapitre gros oeuvre » ← G2 « Chapitre fondations » (ParentId = G1)
 *   L1 (G2) : marché 10 × 37 ; décompte 10 → 370,00     L2 (G1) : marché 10 × 41 ; décompte 10 → 410,00
 *   L3 (sans chapitre) : marché 12 × 53 = 636,00 prévu ; décompte 10 → 530,00
 *   G2 = 370,00 ; G1 = 780,00 ; racine (lot) = 1 310,00 ; décompte : AmountTTC 1 572, AmountToPay 987,65
 *   hors périmètre : projet non habilité, son lot et un décompte
 * </pre>
 */
@Component
public class FixtureImpressionsDecompte {

    public static final String DROIT_IMPRESSION = "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint";
    public static final String TVA = "0.2";

    private final JdbcTemplate jdbc;
    private final FixtureProjetLots lots;
    private final FixtureDecomptes decomptes;

    public FixtureImpressionsDecompte(JdbcTemplate jdbc, FixtureProjetLots lots, FixtureDecomptes decomptes) {
        this.jdbc = jdbc;
        this.lots = lots;
        this.decomptes = decomptes;
    }

    /** {@code codeDecompte} = « 26/IM3-<jeton> » : le nom de fichier attendu remplace « / » par « - ». */
    public record Chantier(String jeton, UUID projet, UUID lot, UUID decompte, String codeDecompte,
                           UUID decompteHorsPerimetre) {
    }

    public Chantier chantier() {
        String jeton = FixtureProjetLots.jeton();
        UUID projet = lots.projet("PI3-" + jeton);
        UUID fournisseur = lots.fournisseur("FI3-" + jeton);
        UUID lot = lots.lot(projet, "LI3-" + jeton, fournisseur);
        decomptes.poser("PrjMarket", lot, "DefaultVat", new BigDecimal(TVA));

        UUID g1 = groupe(lot, "G1", "Chapitre gros oeuvre", null);
        UUID g2 = groupe(lot, "G2", "Chapitre fondations", g1);
        UUID l1 = decomptes.ligneMarche(lot, 1, "10", "37", TVA);
        UUID l2 = decomptes.ligneMarche(lot, 2, "10", "41", TVA);
        UUID l3 = decomptes.ligneMarche(lot, 3, "12", "53", TVA);
        decomptes.poser("PrjMarketLine", l1, "PrjMarketLineGroupingId", g2.toString());
        decomptes.poser("PrjMarketLine", l2, "PrjMarketLineGroupingId", g1.toString());

        String code = "26/IM3-" + jeton;
        UUID decompte = lots.decompte(lot, code, 1,
                Map.of(TTC, new BigDecimal("1572"), A_PAYER, new BigDecimal("987.65")));
        decomptes.ligne(decompte, l1, 1, "10", "0", "37", TVA);
        decomptes.ligne(decompte, l2, 2, "10", "0", "41", TVA);
        decomptes.ligne(decompte, l3, 3, "10", "0", "53", TVA);

        UUID projetHors = lots.projet("PH3-" + jeton);
        UUID lotHors = lots.lot(projetHors, "LH3-" + jeton, fournisseur);
        UUID decompteHors = lots.decompte(lotHors, "26/IH3-" + jeton, 1,
                Map.of(TTC, new BigDecimal("1200"), A_PAYER, new BigDecimal("1000")));
        decomptes.flush();
        return new Chantier(jeton, projet, lot, decompte, code, decompteHors);
    }

    /** Chapitre de bordereau ({@code PrjMarketLineGrouping}) ; {@code parent} nul = premier niveau. */
    public UUID groupe(UUID lot, String code, String description, UUID parent) {
        UUID id = UUID.randomUUID();
        decomptes.flush();
        jdbc.update("""
                        INSERT INTO PrjMarketLineGrouping (PKey, Code, Description, Sorting, ParentId, PrjMarketId, IsStock)
                        VALUES (?, ?, ?, 1, ?, ?, 0)""",
                id.toString(), code, description, parent == null ? null : parent.toString(), lot.toString());
        return id;
    }

    /** Compte habilité sur le projet du chantier, portant exactement ces droits ; {@code suffixe} distinct par compte. */
    public RequestPostProcessor compte(Chantier c, String suffixe, String... droits) {
        return decomptes.compte(c.projet(), c.jeton() + suffixe, droits);
    }
}
