package com.tsix.immocrm.fixtures;

import com.tsix.immocrm.entities.adm.AdmUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lot A de FEATURE-mcp-decomptes.md : chantier et décomptes justes au centime (zéro anomalie), dont chaque test fausse une
 * seule valeur. Bordereau : 10 × 1000 HT à 20 % ; RG 10 %, aucun autre taux.
 */
@Component
public class FixtureControlesDecompte {

    public static final String TABLE_LOT = "PrjMarket";
    public static final String TABLE_BORDEREAU = "PrjMarketLine";
    public static final String TABLE_DECOMPTE = "PrjWorkingOut";
    public static final String TABLE_LIGNE = "PrjWorkingOutLine";
    public static final String TABLE_FACTURE = "BuyDocument";
    public static final String FOURNISSEUR = "CfgTierId";
    public static final String NET = "AmountToPay";
    public static final String TAUX_RG = "WarrantyRatio";
    public static final String PRIX = "1000";
    public static final String TVA = "0.2";

    private static final BigDecimal DIX_POUR_CENT = new BigDecimal("0.1");
    private static final List<String> TERMES_NULS = List.of("AdvanceRatio", "proportionRatio", "insuranceDECRatio",
            "insuranceTRCRatio", "StockPileRatio", "WorkingOutAdvanceAmount", "ProrataRefundAmount", "Fluctuations",
            "FluctuationsOld", "StockAmount", "StockAmountOld", "advanceRest", "insuranceDECRest", "insuranceTRCRest",
            "InsuranceDECAmountMax", "InsuranceTRCAmountMax", "WorkingOutAdvanceAmountRestAtCreation", "AmountRegul",
            "AdvanceAmount", "proportionAmount", "insuranceDECAmount", "insuranceTRCAmount", "nonRefundableRetainer",
            "extraAmount", "StockAmountToPay", "FluctuationsToPay");
    private static final List<String> INDICATEURS_FAUX = List.of("AdvanceBasedOnAmount", "WarrantyBasedOnAmount",
            "TRCBasedOnAmount", "DECBasedOnAmount", "ProrataBasedOnAmount", "FinalWorkingOut");

    private final JdbcTemplate jdbc;
    private final FixtureProjetLots lots;
    private final FixtureDecomptes decomptes;

    public FixtureControlesDecompte(JdbcTemplate jdbc, FixtureProjetLots lots, FixtureDecomptes decomptes) {
        this.jdbc = jdbc;
        this.lots = lots;
        this.decomptes = decomptes;
    }

    /** {@code bordereau} = l'unique ligne du lot ; {@code lecteur} = compte habilité sur le projet, sans aucun droit d'écriture. */
    public record Chantier(String jeton, UUID projet, UUID fournisseur, UUID lot, UUID bordereau,
                           RequestPostProcessor lecteur) {
    }

    public Chantier chantier() {
        String jeton = FixtureProjetLots.jeton();
        UUID projet = lots.projet("PCD-" + jeton);
        AdmUser compte = lots.compte("mcp." + jeton);
        lots.habiliter(compte, projet);
        return surProjet(jeton, projet, FixtureDossierVente.connecte(compte, "Commercial"));
    }

    /** Second lot du même projet, vu par le même compte. */
    public Chantier autreLot(Chantier c) {
        return surProjet(FixtureProjetLots.jeton(), c.projet(), c.lecteur());
    }

    private Chantier surProjet(String jeton, UUID projet, RequestPostProcessor lecteur) {
        UUID fournisseur = lots.fournisseur("FCD-" + jeton);
        UUID lot = lots.lot(projet, "LCD-" + jeton, fournisseur);
        decomptes.poser(TABLE_LOT, lot, TAUX_RG, DIX_POUR_CENT, "AdvanceRatio", BigDecimal.ZERO, "ProportionRatio",
                BigDecimal.ZERO, "InsuranceDECRatio", BigDecimal.ZERO, "InsuranceTRCRatio", BigDecimal.ZERO,
                "InsuranceDECAmount", BigDecimal.ZERO, "InsuranceTRCAmount", BigDecimal.ZERO, "StockPileRatio",
                BigDecimal.ONE, "DefaultVat", new BigDecimal(TVA), "ExecutedQuantityBasedInsert", false);
        return new Chantier(jeton, projet, fournisseur, lot, ligneBordereau(lot, 1), lecteur);
    }

    public UUID ligneBordereau(UUID lot, int ordre) {
        return decomptes.ligneMarche(lot, ordre, "10", PRIX, TVA);
    }

    /** Décompte juste du {@code numero} mars 2026, avec sa ligne de bordereau. */
    public UUID decompte(Chantier c, int numero, String quantite, String anterieure) {
        UUID d = sansLigne(c, numero, quantite);
        ligne(c, d, quantite, anterieure);
        return d;
    }

    /** Montants justes pour {@code quantite} × 1000 HT, lignes à poser par l'appelant. */
    public UUID sansLigne(Chantier c, int numero, String quantite) {
        UUID d = lots.decompte(c.lot(), "DC" + numero + "-" + c.jeton(), numero, Map.of());
        BigDecimal ht = new BigDecimal(quantite).multiply(new BigDecimal(PRIX));
        BigDecimal tva = ht.multiply(new BigDecimal(TVA));
        BigDecimal ttc = ht.add(tva);
        BigDecimal rg = ttc.multiply(DIX_POUR_CENT);
        BigDecimal net = ttc.subtract(rg);
        List<Object> colonnes = new ArrayList<>(List.of(FOURNISSEUR, c.fournisseur().toString(), TAUX_RG, DIX_POUR_CENT,
                "AmountHT", ht, "AmountVat", tva, "AmountTTC", ttc, "WarrantyAmount", rg, "refundableRetainer", rg,
                "amountToBePaid", ttc, "WorkingOutAmountTTC", net, NET, net));
        TERMES_NULS.forEach(colonne -> colonnes.addAll(List.of(colonne, BigDecimal.ZERO)));
        INDICATEURS_FAUX.forEach(colonne -> colonnes.addAll(List.of(colonne, false)));
        decomptes.poser(TABLE_DECOMPTE, d, colonnes.toArray());
        return d;
    }

    public UUID ligne(Chantier c, UUID decompte, String quantite, String anterieure) {
        return decomptes.ligne(decompte, c.bordereau(), 1, quantite, anterieure, PRIX, TVA);
    }

    /** Pose des colonnes décimales : nom, valeur, nom, valeur… */
    public void nombres(String table, UUID id, String... colonneValeur) {
        Object[] valeurs = new Object[colonneValeur.length];
        for (int i = 0; i < colonneValeur.length; i += 2) {
            valeurs[i] = colonneValeur[i];
            valeurs[i + 1] = new BigDecimal(colonneValeur[i + 1]);
        }
        decomptes.poser(table, id, valeurs);
    }

    /** Ajoute {@code ecart} à un montant stocké du décompte. */
    public void decaler(UUID decompte, String colonne, String ecart) {
        BigDecimal actuel = FixtureDecompteExtras.montant(decomptes.lire(decompte, colonne), colonne);
        decomptes.poser(TABLE_DECOMPTE, decompte, colonne, actuel.add(new BigDecimal(ecart)));
    }

    /** Ligne libre : {@code PrjMarketLineId} NULL (un NULL lié sans type est refusé par SQL Server). */
    public void detacherDuBordereau(UUID ligne) {
        decomptes.flush();
        jdbc.update("UPDATE PrjWorkingOutLine SET PrjMarketLineId = NULL WHERE PKey = ?", ligne.toString());
    }

    /** Facture du décompte au nom du fournisseur du lot. */
    public UUID facture(Chantier c, UUID decompte, String net) {
        UUID facture = lots.facture(decompte, "FA-" + FixtureProjetLots.jeton(), new BigDecimal(net));
        decomptes.poser(TABLE_FACTURE, facture, FOURNISSEUR, c.fournisseur().toString());
        return facture;
    }

    public void reglement(UUID facture, String montant, String statut) {
        lots.reglement(facture, "RG-" + FixtureProjetLots.jeton(), new BigDecimal(montant), statut);
    }
}
