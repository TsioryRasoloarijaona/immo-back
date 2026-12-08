package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.domain.StatutReglement;
import com.tsix.immocrm.domain.achat.AlerteClotureCommande;
import com.tsix.immocrm.domain.achat.ChampDateAchat;
import com.tsix.immocrm.domain.achat.LigneAchatCalculee;
import com.tsix.immocrm.domain.achat.NatureDocumentAchat;
import com.tsix.immocrm.domain.achat.PointageReglement;
import com.tsix.immocrm.domain.achat.SoldeDocumentAchat;
import com.tsix.immocrm.dto.achat.ActionsPieceAchatDto;
import com.tsix.immocrm.dto.achat.AvoirAchatDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.HistoriqueDocumentAchatDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.LigneDocumentAchatDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.ReglementDocumentAchatDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.VentilationDocumentAchatDto;
import com.tsix.immocrm.dto.achat.DocumentAchatListItemDto;
import com.tsix.immocrm.dto.achat.FiltresDocumentsAchat;
import com.tsix.immocrm.dto.achat.PieceLieeAchatDto;
import com.tsix.immocrm.dto.achat.RecapTvaAchatDto;
import com.tsix.immocrm.dto.achat.RetenuesAvancesAchatDto;
import com.tsix.immocrm.dto.achat.RetenuesAvancesAchatDto.RetenueAchatDto;
import com.tsix.immocrm.dto.achat.VentilationProjetAchatDto;
import com.tsix.immocrm.dto.achat.ReferentielsAchatDto.FournisseurAchatDto;
import com.tsix.immocrm.dto.achat.ReferentielsAchatDto.ProjetAchatDto;
import com.tsix.immocrm.dto.achat.ReferentielsAchatDto.SocieteAchatDto;
import com.tsix.immocrm.dto.achat.ReferentielsAchatDto.StatutAchatDto;
import com.tsix.immocrm.dto.achat.ReferentielsAchatDto.TypeLotAchatDto;
import com.tsix.immocrm.services.administration.HistoriqueService;
import com.tsix.immocrm.services.perimetre.PerimetreAchat;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** SQL natif des pièces d'achat : aucune entité {@code Prj*} dans ce lot (FEATURE-achat-lecture-factures.md §4). */
@Component
public class RequetesDocumentsAchat {

    private static final BigDecimal CENT = BigDecimal.valueOf(100);
    private static final String MONTANT = "Amount";
    private static final String ID = "id";
    private static final String PROJETS = "projets";
    private static final String PKEY = "PKey";
    private static final String CODE = "Code";
    private static final String DESCRIPTION = "Description";
    private static final String DOC_DATE = "DocDate";
    private static final String NOTES = "Notes";
    private static final UUID AUCUN = new UUID(0, 0);

    /** Projet visible d'une ligne {@code d} (partie projet de {@link #VISIBLE}) : prévisions de projet. */
    static final String PROJET_VISIBLE = "(d.PrjProjectId IN (:projets) OR (:sansProjet = 1 AND d.PrjProjectId IS NULL)) ";

    /** Société et projet visibles d'une ligne {@code d} sans module : prêts. */
    public static final String SOCIETE_PROJET_VISIBLES ="d.CfgCompanyId IN (:societes) AND " + PROJET_VISIBLE;

    /** Seul prédicat de visibilité d'une pièce {@code d} (R3, R4, R5), lié par {@link #parametres}. */
    static final String VISIBLE = SOCIETE_PROJET_VISIBLES + "AND (:moduleProjet = 0 OR d.AdmModuleId IN "
            + "(SELECT am.PKey FROM AdmModule am WHERE am.Code = N'PRJ')) ";

    /** Catégories de la ventilation de la pièce {@code d}, une chaîne (NULL sans ventilation). */
    static final String CATEGORIES = "(SELECT STRING_AGG(sc.Description, ', ') WITHIN GROUP "
            + "(ORDER BY sc.Description ASC) FROM BuyVentilationCategory v JOIN StlCategory sc ON sc.PKey = v.StlCategoryId "
            + "WHERE v.BuyDocumentId = d.PKey)";

    private static final String PIECES = "SELECT d.PKey, d.Code, d.DocType, d.DocRef, d.Description, d.DocDate, "
            + "d.MaturityDate, d.CfgTierId, t.Description AS FournisseurNom, d.PrjProjectId, p.Code AS ProjetCode, "
            + "d.PrjMarketId, m.Code AS LotCode, c.Code AS SocieteCode, d.BuyDocumentStatusId, bs.Code AS StatutCode, "
            + "bs.Description AS StatutDescription, bs.IsOkForPayement, bs.IsValidatedOnAccounting, d.AmountHT, "
            + "d.AmountVat, d.AmountTTC, d.AmountToPay, (" + SoldeDocumentAchat.SQL_REGLE + ") AS Regle, "
            + "d.Notes, d.AmountRegul, d.FiscalStamp, "
            + "e.Code AS EntiteCode, e.Description AS EntiteDescription, d.UserCreateDateTime, d.UserCreate, "
            + "d.UserUpdateDateTime, d.UserUpdate, dc.DecompteId, dc.DecompteCode, dc.DecompteNumero, "
            + "c.Description AS SocieteNom, mo.Code AS ModuleCode, mo.Description AS ModuleLibelle, d.PrjMarketTypeId, "
            + "mt.Description AS TypeLotLibelle, d.IsClosed, d.IsAccounted, d.OfficeOrderRef, d.PersonToContact, "
            + "bf.Description AS DossierGroupement, cur.Code AS DeviseCode, bs.ColorName, bs.AdmWorkFlowStateTypeId, "
            + CATEGORIES + " AS Categories, "
            + "CASE WHEN d.DocType = 'ORDER' THEN " + AlerteClotureCommande.SQL_HT_FACTURE + " END AS HtFacture "
            + "FROM BuyDocument d LEFT JOIN CfgTier t ON t.PKey = d.CfgTierId "
            + "LEFT JOIN PrjProject p ON p.PKey = d.PrjProjectId LEFT JOIN PrjMarket m ON m.PKey = d.PrjMarketId "
            + "LEFT JOIN CfgCompany c ON c.PKey = d.CfgCompanyId LEFT JOIN StrEntity e ON e.PKey = d.StrEntityId "
            + "LEFT JOIN BuyDocumentStatus bs ON bs.PKey = d.BuyDocumentStatusId "
            + "LEFT JOIN AdmModule mo ON mo.PKey = d.AdmModuleId LEFT JOIN PrjMarketType mt ON mt.PKey = d.PrjMarketTypeId "
            + "LEFT JOIN BuyFolder bf ON bf.Pkey = d.BuyFolderId LEFT JOIN StlCurrency cur ON cur.PKey = d.StlCurrencyId "
            + RequetesReglementsProjet.DECOMPTE + "WHERE " + VISIBLE;

    /** Restriction « mes BC » de {@link RestrictionBonsCommande}, liée par {@link #restreints} ; autres natures libres. */
    static final String RESTRICTION_BC = "(d.DocType <> 'ORDER' OR :declencheur IS NULL "
            + "OR d.CfgTierTriggerId = :declencheur) ";

    private static final String DATE_FILTREE = "CAST(CASE WHEN :echeance = 1 THEN d.MaturityDate ELSE d.DocDate END AS date)";

    private static final String LISTE = PIECES
            + "AND (:toutesNatures = 1 OR d.DocType IN (:natures)) "
            + "AND (:tousStatuts = 1 OR d.BuyDocumentStatusId IN (:statuts)) "
            + "AND (:lot IS NULL OR d.PrjMarketId = :lot) AND (:fournisseur IS NULL OR d.CfgTierId = :fournisseur) "
            + "AND (:tousModules = 1 OR mo.Code IN (:modules)) "
            + "AND (:tousTypes = 1 OR d.PrjMarketTypeId IN (:typesLot)) "
            + "AND (:archive IS NULL OR COALESCE(d.IsClosed, 0) = :archive) "
            + "AND (:comptabilise IS NULL OR COALESCE(d.IsAccounted, 0) = :comptabilise) "
            + "AND (:montantDe IS NULL OR d.AmountToPay >= :montantDe) "
            + "AND (:montantA IS NULL OR d.AmountToPay <= :montantA) "
            + "AND " + RESTRICTION_BC
            + "AND (:renseignee = 0 OR " + DATE_FILTREE + " IS NOT NULL) "
            + "AND (:du IS NULL OR " + DATE_FILTREE + " >= :du) AND (:au IS NULL OR " + DATE_FILTREE + " <= :au) "
            + "AND (:motif IS NULL OR LOWER(d.Code) LIKE :motif OR LOWER(d.DocRef) LIKE :motif "
            + "OR LOWER(d.OfficeOrderRef) LIKE :motif OR LOWER(d.Description) LIKE :motif "
            + "OR LOWER(d.Notes) LIKE :motif OR LOWER(t.Description) LIKE :motif OR LOWER(p.Code) LIKE :motif "
            + "OR LOWER(p.Description) LIKE :motif OR LOWER(m.Code) LIKE :motif OR LOWER(m.Description) LIKE :motif "
            + "OR LOWER(bf.Description) LIKE :motif)";

    private static final String FICHE = PIECES + "AND " + RESTRICTION_BC + "AND d.PKey = :id";

    /** Pièces filles de la fiche : BL et factures d'un BC (Q4 : BuyOrderId ∪ BuyOrderInvoice), avoirs d'une facture. */
    private static final String LIEES = PIECES + "AND " + RESTRICTION_BC
            + "AND ((d.DocType = 'DELIVRY' AND d.BuyOrderId = :id) OR (d.DocType = 'INVOICE' AND (d.BuyOrderId = :id "
            + "OR d.PKey IN (SELECT oi.BuyInvoiceId FROM BuyOrderInvoice oi WHERE oi.BuyOrderId = :id))) "
            + "OR (d.DocType = 'REFUND' AND d.InvoiceSourceId = :id))";

    private static final String CODES_VISIBLES = "SELECT d.PKey, d.Code FROM BuyDocument d WHERE " + VISIBLE + "AND "
            + RESTRICTION_BC + "AND d.PKey IN (:references)";

    private static final String COMPLEMENT = "SELECT d.CfgTierTriggerId, tr.Description AS DeclencheurNom, "
            + "d.PrevisionDeliveryDate, d.Notes2, d.IsSelected, d.BuyQuoteId, d.BuyOrderId, d.InvoiceSourceId, "
            + "d.AdvanceRatio, d.AdvanceAmount, d.AdvanceRest, d.WarrantyRatio, d.WarrantyAmount, d.InsuranceTRCRatio, "
            + "d.InsuranceTRCAmount, d.InsuranceDECRatio, d.InsuranceDECAmount, d.ProportionRatio, d.ProportionAmount, "
            + "d.RetainedAmount, d.WorkingOutAdvanceAmount, d.StockAmountToPay, d.ProrataRefundAmount, d.FluctuationsToPay, "
            + "d.CfgCompanyId, d.AdmModuleId, d.IsFinancialRefund, (SELECT CASE WHEN COUNT(*) = 1 THEN MAX(CAST(v.StlCategoryId AS varchar(36))) END "
            + "FROM BuyVentilationCategory v WHERE v.BuyDocumentId = d.PKey) AS CategorieEnTete "
            + "FROM BuyDocument d LEFT JOIN CfgTier tr ON tr.PKey = d.CfgTierTriggerId WHERE d.PKey = :id";

    private static final String LIGNES = "SELECT BuyDocumentId, Pkey, Sorting, Code, Description, Unity, Quantity, "
            + "UnitPriceHT, UnitPriceTTC, VatRatio, DiscountRatio, FODECRatio, StlCategoryId, Notes FROM BuyDocumentLine "
            + "WHERE BuyDocumentId IN (:ids) ORDER BY Sorting, Code";

    private static final String VENTILATION_PROJETS = "SELECT v.PrjProjectId, p.Code, p.Description, v.VentilationRate "
            + "FROM BuyVentilationExpense v LEFT JOIN PrjProject p ON p.PKey = v.PrjProjectId "
            + "WHERE v.BuyDocumentId = :id ORDER BY p.Code";

    private static final String VENTILATION = "SELECT c.Code, c.Description, v.VentilationRate "
            + "FROM BuyVentilationCategory v LEFT JOIN StlCategory c ON c.PKey = v.StlCategoryId "
            + "WHERE v.BuyDocumentId = :id ORDER BY c.Code";

    private static final String HISTORIQUE = "SELECT h.DocDate, st.Code, st.Description, "
            // Piège : Description et Code n'ont pas la même collation en CI.
            + "COALESCE(NULLIF(u.Description, '') COLLATE DATABASE_DEFAULT, u.Code COLLATE DATABASE_DEFAULT) AS Utilisateur, h.Notes, "
            + "w.Description AS Transition FROM BuyDocumentStatusHistory h "
            + "LEFT JOIN BuyDocumentStatus st ON st.PKey = h.BuyDocumentStatusId "
            + "LEFT JOIN BuyDocumentWorkFlow w ON w.PKey = h.buyDocumentWorkFlowId "
            + "LEFT JOIN AdmUser u ON u.PKey = h.AdmUserId WHERE h.BuyDocumentId = :id ORDER BY h.DocDate";

    private static final String REGLEMENTS = "SELECT s.PKey, s.Code, s.DocDate, ty.Code AS TypeCode, "
            + "ty.Description AS TypeDescription, l.Amount, CASE WHEN " + StatutReglement.SQL_COMPTE_DANS_LES_TOTAUX
            + " THEN 0 ELSE 1 END AS Annule FROM StlSettlementLine l JOIN StlSettlement s ON s.PKey = l.StlSettlementId "
            + "LEFT JOIN StlSettlementType ty ON ty.PKey = s.StlSettlementTypeId WHERE l.BuyDocumentId = :id "
            + "ORDER BY s.DocDate, s.Code";

    /** Règlements d'un BC, un rang par règlement : comme OMRAN {@code StlSettlementView.GetListForOrder} (E-B5). */
    private static final String REGLEMENTS_BC = "SELECT s.PKey, s.Code, s.DocDate, ty.Code AS TypeCode, "
            + "ty.Description AS TypeDescription, s.Amount, CASE WHEN " + StatutReglement.SQL_COMPTE_DANS_LES_TOTAUX
            + " THEN 0 ELSE 1 END AS Annule, s.Status, s.SettlementDate, s.EcheanceDate, s.AmountBase "
            + "FROM StlSettlement s LEFT JOIN StlSettlementType ty ON ty.PKey = s.StlSettlementTypeId "
            + "WHERE EXISTS (SELECT 1 FROM StlSettlementLine l JOIN BuyDocument p ON p.PKey = l.BuyDocumentId "
            + "WHERE l.StlSettlementId = s.PKey AND p.BuyOrderId = :id "
            + "AND (p.ReferenceType = 'ORDER_ADVANCE' OR p.DocType = 'INVOICE')) ORDER BY s.DocDate, s.Code";

    private static final String REGLEMENTS_PIECE = "SELECT COALESCE(s.SettlementDate, s.EcheanceDate) AS DateReglement, "
            + "s.Description, s.AmountBase, l.Amount FROM StlSettlementLine l "
            + "JOIN StlSettlement s ON s.PKey = l.StlSettlementId WHERE l.BuyDocumentId = :id";
    private static final String REGLEMENTS_PIECE_TRIES = REGLEMENTS_PIECE + " ORDER BY DateReglement";

    /** Règlements de la facture ∪ ceux de l'avance (DOCUMENT_TO_PAY) de son BC : SQL du rapport OMRAN « Paiement Approuvé ». */
    private static final String REGLEMENTS_IMPRIMES = REGLEMENTS_PIECE + " UNION ALL "
            + "SELECT COALESCE(s.SettlementDate, s.EcheanceDate), CONCAT(s.Description, ' (avance B.C.)'), s.AmountBase, "
            + "l.Amount FROM StlSettlementLine l JOIN StlSettlement s ON s.PKey = l.StlSettlementId "
            + "JOIN BuyDocument dtp ON dtp.PKey = l.BuyDocumentId AND dtp.DocType = 'DOCUMENT_TO_PAY' "
            + "JOIN BuyDocument bc ON bc.PKey = dtp.BuyOrderId AND bc.DocType = 'ORDER' "
            + "JOIN BuyDocument f ON f.BuyOrderId = bc.PKey AND f.PKey = :id ORDER BY DateReglement";

    private static final String STATUTS = "SELECT PKey, Code, Description, IsOkForPayement, IsValidatedOnAccounting, "
            + "Sorting FROM BuyDocumentStatus ORDER BY Sorting, Code";

    private static final String PROJETS_VISIBLES = "SELECT PKey, Code, Description FROM PrjProject "
            + "WHERE PKey IN (:projets) ORDER BY Code";

    private static final String FOURNISSEURS = "SELECT DISTINCT t.PKey, t.Description FROM BuyDocument d "
            + "JOIN CfgTier t ON t.PKey = d.CfgTierId WHERE " + VISIBLE + "ORDER BY t.Description";

    private static final String SOCIETES = "SELECT PKey, Code, Description FROM CfgCompany "
            + "WHERE PKey IN (:societes) ORDER BY Code";

    private static final String TYPES_LOT = "SELECT PKey, Code, Description FROM PrjMarketType ORDER BY Description, Code";

    /** En-tête de la fiche : la ligne de liste et les colonnes propres à la fiche. */
    record Entete(DocumentAchatListItemDto document, String notes, BigDecimal regularisation, BigDecimal timbreFiscal,
                  boolean valideComptabilite, String entiteCode, String entiteDescription, LocalDateTime dateCreation,
                  String creePar, LocalDateTime dateModification, String modifiePar) {

        /** {@code visibles} : code des pièces désignées par l'en-tête que le compte voit ; les autres sortent à null. */
        DocumentAchatDetailDto avec(DocumentAchatListItemDto piece, Complement c, Onglets o, Map<UUID, String> visibles,
                                    ActionsPieceAchatDto actions) {
            return new DocumentAchatDetailDto(piece, notes, regularisation, timbreFiscal, valideComptabilite,
                    entiteCode, entiteDescription, dateCreation, creePar, dateModification, modifiePar, o.lignes(),
                    o.ventilation(), o.historique(), o.reglements(), c.declencheurId(), c.declencheurNom(),
                    c.dateLivraisonSouhaitee(), c.note2(), c.devisSelectionne(), o.avoirsMontant(), c.retenuesAvances(),
                    visible(c.devisOrigineId(), visibles), visibles.get(c.devisOrigineId()),
                    visible(c.bonCommandeId(), visibles), visibles.get(c.bonCommandeId()),
                    visible(c.factureSourceId(), visibles), visibles.get(c.factureSourceId()), o.recapTva(),
                    o.ventilationProjets(), o.bonsLivraison(), o.factures(), o.avoirs(), actions, c.societeId(),
                    c.moduleId(), c.categorieId(), c.avoirFinancier());
        }

        private static UUID visible(UUID id, Map<UUID, String> visibles) {
            return visibles.containsKey(id) ? id : null;
        }
    }

    /** Colonnes d'en-tête propres à la fiche (E2), lues sans filtre : la pièce a déjà passé {@link #FICHE}. */
    record Complement(UUID declencheurId, String declencheurNom, LocalDate dateLivraisonSouhaitee, String note2,
                      boolean devisSelectionne, RetenuesAvancesAchatDto retenuesAvances, UUID devisOrigineId,
                      UUID bonCommandeId, UUID factureSourceId, UUID societeId, UUID moduleId, UUID categorieId,
                      Boolean avoirFinancier) {

        List<UUID> references() {
            return Stream.of(devisOrigineId, bonCommandeId, factureSourceId).filter(Objects::nonNull).toList();
        }
    }

    /** Onglets de la fiche et le montant des avoirs, calculés par {@code FicheAchatService}. */
    record Onglets(List<LigneDocumentAchatDto> lignes, List<RecapTvaAchatDto> recapTva,
                   List<VentilationDocumentAchatDto> ventilation, List<VentilationProjetAchatDto> ventilationProjets,
                   List<HistoriqueDocumentAchatDto> historique, List<ReglementDocumentAchatDto> reglements,
                   List<PieceLieeAchatDto> bonsLivraison, List<PieceLieeAchatDto> factures, List<AvoirAchatDto> avoirs,
                   BigDecimal avoirsMontant) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    RequetesDocumentsAchat(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Paramètres de {@link #VISIBLE} ; une liste vide devient un UUID qui ne désigne rien (SQL Server refuse IN ()). */
    public static MapSqlParameterSource parametres(PerimetreAchat perimetre) {
        return new MapSqlParameterSource("societes", nonVide(perimetre.societes()))
                .addValue(PROJETS, nonVide(perimetre.projets()))
                .addValue("sansProjet", perimetre.sansProjet() ? 1 : 0)
                .addValue("moduleProjet", perimetre.moduleProjet() ? 1 : 0);
    }

    /** Paramètres de {@link #VISIBLE} et de {@link #RESTRICTION_BC} ({@code declencheur} nul = aucune restriction). */
    private static MapSqlParameterSource restreints(PerimetreAchat perimetre, UUID declencheur) {
        return parametres(perimetre).addValue("declencheur", texte(declencheur), Types.VARCHAR);
    }

    private static List<String> nonVide(Collection<UUID> ids) {
        return textes(ids.isEmpty() ? List.of(AUCUN) : ids);
    }

    /**
     * Pièces du {@code perimetre} retenues par les filtres, solde calculé, sans tri ; {@code declencheur} non nul
     * restreint au déclencheur ({@code CfgTierTriggerId}).
     */
    List<DocumentAchatListItemDto> pieces(PerimetreAchat perimetre, FiltresDocumentsAchat f, UUID declencheur) {
        boolean renseignee = Boolean.TRUE.equals(f.dateRenseignee());
        MapSqlParameterSource p = restreints(perimetre, declencheur)
                .addValue("toutesNatures", f.natures().isEmpty() ? 1 : 0)
                .addValue("natures", codes(f.natures()))
                .addValue("tousStatuts", f.statutIds().isEmpty() ? 1 : 0)
                // SQL Server convertit la liste même quand :tousStatuts = 1 : un UUID valide, jamais ''.
                .addValue("statuts", nonVide(f.statutIds()))
                .addValue("tousModules", f.modules().isEmpty() ? 1 : 0)
                .addValue("modules", codes(f.modules()))
                .addValue("tousTypes", f.typeLotIds().isEmpty() ? 1 : 0)
                .addValue("typesLot", nonVide(f.typeLotIds()))
                .addValue("lot", texte(f.lotId()), Types.VARCHAR)
                .addValue("fournisseur", texte(f.fournisseurId()), Types.VARCHAR)
                .addValue("archive", f.archive(), Types.BIT)
                .addValue("comptabilise", f.comptabilise(), Types.BIT)
                .addValue("montantDe", f.montantDe(), Types.DECIMAL)
                .addValue("montantA", f.montantA(), Types.DECIMAL)
                .addValue("echeance", f.champDate() == ChampDateAchat.ECHEANCE ? 1 : 0)
                .addValue("renseignee", renseignee ? 1 : 0)
                .addValue("du", renseignee ? null : f.du(), Types.DATE)
                .addValue("au", renseignee ? null : f.au(), Types.DATE)
                .addValue("motif", f.search() == null ? null
                        : HistoriqueService.motif(f.search().trim().toLowerCase(Locale.ROOT)), Types.NVARCHAR);
        return jdbc.query(LISTE, p, (rs, n) -> piece(rs));
    }

    private static List<String> codes(List<? extends Enum<?>> valeurs) {
        return valeurs.isEmpty() ? List.of("") : valeurs.stream().map(Enum::name).toList();
    }

    Optional<Entete> entete(PerimetreAchat perimetre, UUID declencheur, UUID id) {
        return jdbc.query(FICHE, restreints(perimetre, declencheur).addValue(ID, id.toString()), (rs, n) -> new Entete(piece(rs),
                        chaine(rs, NOTES), rs.getBigDecimal("AmountRegul"), rs.getBigDecimal("FiscalStamp"),
                        rs.getBoolean("IsValidatedOnAccounting"), chaine(rs, "EntiteCode"),
                        chaine(rs, "EntiteDescription"), horodatage(rs, "UserCreateDateTime"), chaine(rs, "UserCreate"),
                        horodatage(rs, "UserUpdateDateTime"), chaine(rs, "UserUpdate")))
                .stream().findFirst();
    }

    /** Pièces filles visibles de la pièce {@code id} (voir {@link #LIEES}), sans tri. */
    List<DocumentAchatListItemDto> liees(PerimetreAchat perimetre, UUID declencheur, UUID id) {
        return jdbc.query(LIEES, restreints(perimetre, declencheur).addValue(ID, id.toString()), (rs, n) -> piece(rs));
    }

    /** Code de chaque pièce de {@code references} visible du compte ; les autres sont absentes. */
    Map<UUID, String> codesVisibles(PerimetreAchat perimetre, UUID declencheur, List<UUID> references) {
        Map<UUID, String> codes = new HashMap<>();
        if (!references.isEmpty()) {
            jdbc.query(CODES_VISIBLES, restreints(perimetre, declencheur).addValue("references", textes(references)),
                    (RowCallbackHandler) rs -> codes.put(uuid(rs, PKEY), chaine(rs, CODE)));
        }
        return codes;
    }

    Complement complement(UUID id) {
        return jdbc.queryForObject(COMPLEMENT, Map.of(ID, id.toString()), (rs, n) -> new Complement(
                uuid(rs, "CfgTierTriggerId"), chaine(rs, "DeclencheurNom"), jour(rs, "PrevisionDeliveryDate"),
                chaine(rs, "Notes2"), rs.getBoolean("IsSelected"), new RetenuesAvancesAchatDto(retenue(rs, "Advance"),
                rs.getBigDecimal("AdvanceRest"), retenue(rs, "Warranty"), retenue(rs, "InsuranceTRC"),
                retenue(rs, "InsuranceDEC"), retenue(rs, "Proportion"), rs.getBigDecimal("RetainedAmount"),
                rs.getBigDecimal("WorkingOutAdvanceAmount"), rs.getBigDecimal("StockAmountToPay"),
                rs.getBigDecimal("ProrataRefundAmount"), rs.getBigDecimal("FluctuationsToPay")),
                uuid(rs, "BuyQuoteId"), uuid(rs, "BuyOrderId"), uuid(rs, "InvoiceSourceId"), uuid(rs, "CfgCompanyId"),
                uuid(rs, "AdmModuleId"), uuid(rs, "CategorieEnTete"), rs.getObject("IsFinancialRefund", Boolean.class)));
    }

    private static RetenueAchatDto retenue(ResultSet rs, String prefixe) throws SQLException {
        return new RetenueAchatDto(rs.getBigDecimal(prefixe + "Ratio"), rs.getBigDecimal(prefixe + MONTANT));
    }

    /** Lignes des pièces {@code ids}, colonnes calculées par {@link LigneAchatCalculee}, par pièce dans l'ordre Sorting. */
    Map<UUID, List<LigneDocumentAchatDto>> lignes(List<UUID> ids) {
        return jdbc.query(LIGNES, Map.of("ids", textes(ids)), (rs, n) -> Map.entry(uuid(rs, "BuyDocumentId"), ligne(rs)))
                .stream().collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private static LigneDocumentAchatDto ligne(ResultSet rs) throws SQLException {
        BigDecimal quantite = rs.getBigDecimal("Quantity");
        BigDecimal prix = rs.getBigDecimal("UnitPriceHT");
        BigDecimal tva = rs.getBigDecimal("VatRatio");
        BigDecimal remise = rs.getBigDecimal("DiscountRatio");
        BigDecimal fodec = rs.getBigDecimal("FODECRatio");
        LigneAchatCalculee calcul = LigneAchatCalculee.de(prix, quantite, remise, fodec, tva);
        return new LigneDocumentAchatDto(uuid(rs, "Pkey"), (Integer) rs.getObject("Sorting"), chaine(rs, DESCRIPTION),
                chaine(rs, "Unity"), quantite, prix, pourcent(tva), pourcent(remise), chaine(rs, CODE),
                pourcent(fodec == null ? BigDecimal.ZERO : fodec), rs.getBigDecimal("UnitPriceTTC"),
                calcul.prixUnitaireHTNet(), calcul.totalHT(), calcul.totalTVA(), calcul.totalTTC(),
                uuid(rs, "StlCategoryId"), chaine(rs, NOTES));
    }

    List<VentilationProjetAchatDto> ventilationProjets(UUID id) {
        return jdbc.query(VENTILATION_PROJETS, Map.of(ID, id.toString()), (rs, n) -> new VentilationProjetAchatDto(
                uuid(rs, "PrjProjectId"), chaine(rs, CODE), chaine(rs, DESCRIPTION), rs.getBigDecimal("VentilationRate")));
    }

    List<VentilationDocumentAchatDto> ventilation(UUID id) {
        return jdbc.query(VENTILATION, Map.of(ID, id.toString()), (rs, n) -> new VentilationDocumentAchatDto(
                chaine(rs, CODE), chaine(rs, DESCRIPTION), rs.getBigDecimal("VentilationRate")));
    }

    List<HistoriqueDocumentAchatDto> historique(UUID id) {
        return jdbc.query(HISTORIQUE, Map.of(ID, id.toString()), (rs, n) -> new HistoriqueDocumentAchatDto(
                horodatage(rs, DOC_DATE), chaine(rs, CODE), chaine(rs, DESCRIPTION), chaine(rs, "Utilisateur"),
                chaine(rs, NOTES), chaine(rs, "Transition")));
    }

    List<ReglementDocumentAchatDto> reglements(UUID id) {
        return jdbc.query(REGLEMENTS, Map.of(ID, id.toString()), (rs, n) -> new ReglementDocumentAchatDto(
                uuid(rs, PKEY), chaine(rs, CODE), jour(rs, DOC_DATE), chaine(rs, "TypeCode"),
                chaine(rs, "TypeDescription"), rs.getBigDecimal(MONTANT), rs.getInt("Annule") == 1));
    }

    List<ReglementDocumentAchatDto> reglementsCommande(UUID id, LocalDate aujourdhui) {
        return jdbc.query(REGLEMENTS_BC, Map.of(ID, id.toString()), (rs, n) -> {
            String etat = chaine(rs, "Status");
            LocalDate pointage = jour(rs, "SettlementDate");
            PointageReglement p = PointageReglement.de(etat, pointage, jour(rs, "EcheanceDate"), aujourdhui);
            return new ReglementDocumentAchatDto(uuid(rs, PKEY), chaine(rs, CODE), jour(rs, DOC_DATE),
                    chaine(rs, "TypeCode"), chaine(rs, "TypeDescription"), rs.getBigDecimal(MONTANT),
                    rs.getInt("Annule") == 1, etat, pointage, p.prevue(), p.reporte(), p.reportee(),
                    rs.getBigDecimal("AmountBase"));
        });
    }

    /** Règlement imprimé sur « Paiement Approuvé » : date de pointage à défaut d'échéance, montant brut, affectation. */
    public record LigneReglementImprime(LocalDate date, String description, BigDecimal montant, BigDecimal affectation) {
    }

    List<LigneReglementImprime> reglementsPaiementApprouve(UUID id) {
        return reglementsImprimes(REGLEMENTS_IMPRIMES, id);
    }

    /** Règlements de la pièce seule (avoir, pièce à payer) : sans l'union « avance B.C. » de la facture. */
    List<LigneReglementImprime> reglementsPiece(UUID id) {
        return reglementsImprimes(REGLEMENTS_PIECE_TRIES, id);
    }

    private List<LigneReglementImprime> reglementsImprimes(String sql, UUID id) {
        return jdbc.query(sql, Map.of(ID, id.toString()), (rs, n) -> new LigneReglementImprime(
                jour(rs, "DateReglement"), chaine(rs, DESCRIPTION), rs.getBigDecimal("AmountBase"),
                rs.getBigDecimal(MONTANT)));
    }

    List<StatutAchatDto> statuts() {
        return jdbc.query(STATUTS, (rs, n) -> new StatutAchatDto(uuid(rs, PKEY), chaine(rs, CODE),
                chaine(rs, DESCRIPTION), rs.getBoolean("IsOkForPayement"), rs.getBoolean("IsValidatedOnAccounting"),
                (Integer) rs.getObject("Sorting")));
    }

    List<ProjetAchatDto> projets(Collection<UUID> projets) {
        return jdbc.query(PROJETS_VISIBLES, Map.of(PROJETS, textes(projets)), (rs, n) -> new ProjetAchatDto(
                uuid(rs, PKEY), chaine(rs, CODE), chaine(rs, DESCRIPTION)));
    }

    List<FournisseurAchatDto> fournisseurs(PerimetreAchat perimetre) {
        return jdbc.query(FOURNISSEURS, parametres(perimetre), (rs, n) -> new FournisseurAchatDto(
                uuid(rs, PKEY), chaine(rs, DESCRIPTION)));
    }

    List<SocieteAchatDto> societes(Collection<UUID> societes) {
        return jdbc.query(SOCIETES, Map.of("societes", textes(societes)), (rs, n) -> new SocieteAchatDto(
                uuid(rs, PKEY), chaine(rs, CODE), chaine(rs, DESCRIPTION)));
    }

    List<TypeLotAchatDto> typesLot() {
        return jdbc.query(TYPES_LOT, (rs, n) -> new TypeLotAchatDto(uuid(rs, PKEY), chaine(rs, CODE),
                chaine(rs, DESCRIPTION)));
    }

    private static DocumentAchatListItemDto piece(ResultSet rs) throws SQLException {
        SoldeDocumentAchat solde = SoldeDocumentAchat.de(rs.getBigDecimal("AmountToPay"), rs.getBigDecimal("Regle"));
        String nature = chaine(rs, "DocType");
        BigDecimal ht = rs.getBigDecimal("AmountHT");
        boolean aCloturer = AlerteClotureCommande.aCloturer(nature, ht, rs.getBigDecimal("HtFacture"),
                uuid(rs, "AdmWorkFlowStateTypeId"));
        return new DocumentAchatListItemDto(uuid(rs, PKEY), chaine(rs, CODE), nature,
                NatureDocumentAchat.libelleDe(nature), chaine(rs, "DocRef"), chaine(rs, DESCRIPTION),
                jour(rs, DOC_DATE), jour(rs, "MaturityDate"), uuid(rs, "CfgTierId"), chaine(rs, "FournisseurNom"),
                uuid(rs, "PrjProjectId"), chaine(rs, "ProjetCode"), uuid(rs, "PrjMarketId"), chaine(rs, "LotCode"),
                chaine(rs, "SocieteCode"), uuid(rs, "BuyDocumentStatusId"), chaine(rs, "StatutCode"),
                chaine(rs, "StatutDescription"), rs.getBoolean("IsOkForPayement"), ht,
                rs.getBigDecimal("AmountVat"), rs.getBigDecimal("AmountTTC"), solde.montantAPayer(),
                solde.montantRegle(), solde.resteARegler(), solde.solde(), solde.tropRegle(), solde.aDeduire(),
                uuid(rs, "DecompteId"), chaine(rs, "DecompteCode"), (Integer) rs.getObject("DecompteNumero"),
                chaine(rs, "SocieteNom"), chaine(rs, "ModuleCode"), chaine(rs, "ModuleLibelle"),
                uuid(rs, "PrjMarketTypeId"), chaine(rs, "TypeLotLibelle"), rs.getBoolean("IsClosed"),
                rs.getBoolean("IsAccounted"), chaine(rs, "OfficeOrderRef"), chaine(rs, "PersonToContact"),
                chaine(rs, "DossierGroupement"), chaine(rs, "Categories"), chaine(rs, "DeviseCode"), null, aCloturer,
                chaine(rs, "ColorName"), null);
    }

    static List<String> textes(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).toList();
    }

    static String texte(UUID id) {
        return id == null ? null : id.toString();
    }

    static String chaine(ResultSet rs, String colonne) throws SQLException {
        String valeur = rs.getString(colonne);
        return valeur == null || valeur.isBlank() ? null : valeur;
    }

    static UUID uuid(ResultSet rs, String colonne) throws SQLException {
        String valeur = rs.getString(colonne);
        return valeur == null ? null : UUID.fromString(valeur);
    }

    private static LocalDateTime horodatage(ResultSet rs, String colonne) throws SQLException {
        return rs.getObject(colonne, LocalDateTime.class);
    }

    static LocalDate jour(ResultSet rs, String colonne) throws SQLException {
        LocalDateTime valeur = horodatage(rs, colonne);
        return valeur == null ? null : valeur.toLocalDate();
    }

    private static BigDecimal pourcent(BigDecimal fraction) {
        return fraction == null ? null : fraction.multiply(CENT).stripTrailingZeros();
    }
}
