package com.tsix.immocrm.services.achat;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.tsix.immocrm.services.achat.RequetesDocumentsAchat.chaine;
import static com.tsix.immocrm.services.achat.RequetesDocumentsAchat.jour;
import static com.tsix.immocrm.services.achat.RequetesDocumentsAchat.textes;

/** Données des impressions d'un décaissement absentes de la fiche (FEATURE-imp2-impression-reglements.md R4). */
@Component
public class RequetesImpressionReglement {

    /** Société, tiers liés, compte bancaire (RIB, devise, adresses) et remise au siège du règlement. */
    public record EnTete(String adresse1, String adresse2, String adresse3, String ville, String matricule,
                         String telephone, String telecopie, String codeComptableTiers, String payeur,
                         String tiersAutrui, String notaire, String rib, String devise, String adresseCompte,
                         String adresseAgence, boolean remis, LocalDate dateRemise, List<String> documentsJoints) {
    }

    /** Pièce d'une ligne d'affectation : date, N° (DocRef sinon Code), B.C., net à payer, notes, catégories. */
    public record Piece(UUID ligneId, LocalDate date, String numero, String bonCommande, BigDecimal netAPayer,
                        String notes, String categorie) {
    }

    /** Certificat de retenue à la source : montants stockés (NULL → 0), entité payeuse et tiers bénéficiaire. */
    public record Retenue(String numero, LocalDate date, BigDecimal taux, BigDecimal brut, BigDecimal retenue,
                          BigDecimal net, String matricule, String societe, String adresseSociete,
                          String villeSociete, boolean personne, String identifiantTiers, String tiers,
                          String adresseTiers) {
    }

    private static final String ID = "id";

    private static final String RETENUE = "SELECT s.RSSheetCode, s.DocDate, s.RsRatio, s.AmountBase, s.AmountRS, "
            + "s.Amount, co.FiscalNumber, co.Description AS Societe, co.Address, co.Address2, co.Address3, "
            + "co.ZipCode, co.City, ti.Description AS Tiers, ti.FiscalCode, ti.IDNumber, ti.Address AS TiersAdresse, "
            + "ti.Address2 AS TiersAdresse2, ti.Address3 AS TiersAdresse3, ti.ZipCode AS TiersCodePostal, "
            + "ci.Description AS TiersVille, ISNULL(sf.IsPerson, 0) AS Personne FROM StlSettlement s "
            + "LEFT JOIN CfgCompany co ON co.PKey = s.CfgCompanyId LEFT JOIN CfgTier ti ON ti.PKey = s.TierId "
            + "LEFT JOIN AdmCity ci ON ci.PKey = ti.AdmCityId "
            + "LEFT JOIN AdmSocialForm sf ON sf.PKey = ti.AdmSocialFormId WHERE s.PKey = :id";

    private static final String EN_TETE = "SELECT co.Address, co.Address2, co.Address3, co.City, co.FiscalNumber, "
            + "co.Phone, co.Fax, ti.CodeCountable, py.Description AS Payeur, ot.Description AS Autrui, "
            + "av.Description AS Notaire, ISNULL(ac.BankCode, '') + ISNULL(ac.AgencyCode, '') "
            + "+ ISNULL(ac.AccountNumber, '') + ISNULL(ac.AccountKey, '') AS Rib, ac.CurrencyCode, "
            + "COALESCE(ac.CompanyAddress, co.Address) AS AdresseCompte, ac.AgencyAddress, "
            + "ISNULL(s.IsDcoumentDeliveredToCenter, 0) AS Remis, s.DeliveredToCenterDate "
            + "FROM StlSettlement s LEFT JOIN CfgCompany co ON co.PKey = s.CfgCompanyId "
            + "LEFT JOIN CfgTier ti ON ti.PKey = s.TierId LEFT JOIN CfgTier py ON py.PKey = s.TierPayerId "
            + "LEFT JOIN CfgTier ot ON ot.PKey = s.CfgTierOtherId LEFT JOIN CfgTier av ON av.PKey = s.CfgLawyerId "
            + "LEFT JOIN StlAccount ac ON ac.PKey = s.StlAccountId WHERE s.PKey = :id";

    private static final String DOCUMENTS_JOINTS = "SELECT t.Description FROM StlSettlementDocumentToAttach a "
            + "JOIN AdmAttachedFileType t ON t.PKey = a.AdmAttachedFileTypeId WHERE a.StlSettlementId = :id "
            + "ORDER BY t.Description ASC";

    private static final String PIECES = "SELECT lv.PKey AS LigneId, COALESCE(d.DocDate, sd.DocDate) AS DatePiece, "
            + "COALESCE(d.DocRef, d.Code, sd.DocRef, sd.Code) AS Numero, d.OfficeOrderRef, "
            + "COALESCE(d.AmountToPay, sd.AmountToPay) AS NetAPayer, COALESCE(d.Notes, sd.Notes) AS Notes, "
            + RequetesDocumentsAchat.CATEGORIES + " AS Categorie FROM StlSettlementLine lv "
            + "LEFT JOIN BuyDocument d ON d.PKey = lv.BuyDocumentId "
            + "LEFT JOIN StlDocument sd ON sd.PKey = lv.StlDocumentId WHERE lv.PKey IN (:ids)";

    private final NamedParameterJdbcTemplate jdbc;

    RequetesImpressionReglement(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public EnTete enTete(UUID reglementId) {
        Map<String, String> id = Map.of(ID, reglementId.toString());
        List<String> documents = jdbc.queryForList(DOCUMENTS_JOINTS, id, String.class);
        return Objects.requireNonNull(jdbc.queryForObject(EN_TETE, id, (rs, n) -> new EnTete(chaine(rs, "Address"), chaine(rs, "Address2"),
                chaine(rs, "Address3"), chaine(rs, "City"), chaine(rs, "FiscalNumber"), chaine(rs, "Phone"),
                chaine(rs, "Fax"), chaine(rs, "CodeCountable"), chaine(rs, "Payeur"), chaine(rs, "Autrui"),
                chaine(rs, "Notaire"), chaine(rs, "Rib"), chaine(rs, "CurrencyCode"), chaine(rs, "AdresseCompte"),
                chaine(rs, "AgencyAddress"), rs.getBoolean("Remis"), jour(rs, "DeliveredToCenterDate"), documents)));
    }

    public Retenue retenue(UUID reglementId) {
        return Objects.requireNonNull(jdbc.queryForObject(RETENUE, Map.of(ID, reglementId.toString()), (rs, n) -> {
            boolean personne = rs.getBoolean("Personne");
            return new Retenue(chaine(rs, "RSSheetCode"), jour(rs, "DocDate"), zero(rs, "RsRatio"),
                    zero(rs, "AmountBase"), zero(rs, "AmountRS"), zero(rs, "Amount"), chaine(rs, "FiscalNumber"),
                    chaine(rs, "Societe"), jointes(rs, "Address", "Address2", "Address3", "ZipCode", "City"),
                    chaine(rs, "City"), personne, chaine(rs, personne ? "IDNumber" : "FiscalCode"),
                    chaine(rs, "Tiers"), jointes(rs, "TiersAdresse", "TiersAdresse2", "TiersAdresse3",
                    "TiersCodePostal", "TiersVille"));
        }));
    }

    private static BigDecimal zero(ResultSet rs, String colonne) throws SQLException {
        return Objects.requireNonNullElse(rs.getBigDecimal(colonne), BigDecimal.ZERO);
    }

    /** Colonnes non vides séparées par une espace. */
    private static String jointes(ResultSet rs, String... colonnes) throws SQLException {
        StringJoiner valeurs = new StringJoiner(" ");
        for (String colonne : colonnes) {
            String valeur = chaine(rs, colonne);
            if (valeur != null) {
                valeurs.add(valeur.trim());
            }
        }
        return valeurs.toString();
    }

    /** Pièces des lignes d'affectation désignées (les lignes visibles de la fiche), par identifiant de ligne. */
    public Map<UUID, Piece> pieces(Collection<UUID> lignes) {
        if (lignes.isEmpty()) {
            return Map.of();
        }
        return jdbc.query(PIECES, Map.of("ids", textes(lignes)), (rs, n) -> new Piece(
                        RequetesDocumentsAchat.uuid(rs, "LigneId"), jour(rs, "DatePiece"), chaine(rs, "Numero"),
                        chaine(rs, "OfficeOrderRef"), rs.getBigDecimal("NetAPayer"), chaine(rs, "Notes"),
                        chaine(rs, "Categorie")))
                .stream().collect(Collectors.toMap(Piece::ligneId, Function.identity()));
    }
}
