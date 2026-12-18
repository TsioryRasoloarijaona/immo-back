package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.StatutReglement;
import com.tsix.immocrm.domain.projet.CalculDecompte;
import com.tsix.immocrm.entities.buy.BuyDocumentLine;
import com.tsix.immocrm.entities.prj.PrjMarketLine;
import com.tsix.immocrm.entities.prj.PrjMarketLineGrouping;
import com.tsix.immocrm.entities.prj.PrjWorkingOutLine;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Ligne;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Paiement;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Rang;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.tsix.immocrm.services.projet.ImpressionDecompte.z;

/** Données d'un lot partagées par les impressions du décompte (IMP-3) et du lot (IMP-6a) : bordereau, prévu, paiements. */
@Component
class DonneesImpressionLot {

    private static final String LOT = "lot";
    // Vue OMRAN BuyBalanceSheetView ; :borne = 1 (décompte, FEATURE-imp3 R4 §8) : datés ≤ :date, pièces d'avance et
    // règlements annulés compris ; :borne = 0 (lot, FEATURE-imp6 décision 7) : sans borne, sans avance ni annulé.
    private static final String PIECES_ET_REGLEMENTS = """
            SELECT CAST(d.DocDate AS date), COALESCE(d.Description, d.Code), d.Notes,
                   IIF(d.DocType = 'REFUND', 0, d.AmountToPay), IIF(d.DocType = 'REFUND', d.AmountToPay, 0)
            FROM BuyDocument d
            WHERE (:borne = 0 OR CAST(d.DocDate AS date) <= :date)
              AND (d.PrjMarketId = :lot OR d.PKey IN (SELECT wo.BuyDocumentId FROM PrjWorkingOut wo WHERE wo.PrjMarketId = :lot))
              AND ((:borne = 1 AND d.ReferenceType IN ('MARKET_ADVANCE', 'MARKET_WARRANTY', 'WORKINGOUT_ADVANCE', 'ORDER_ADVANCE'))
                   OR d.DocType = 'INVOICE' OR (d.DocType = 'REFUND' AND d.IsFinancialRefund = 1))
            UNION ALL
            SELECT CAST(s.DocDate AS date), COALESCE(s.Description, s.Code), d.Notes,
                   IIF(s.IsCredit = 1, l.Amount, 0), IIF(s.IsCredit = 0, l.Amount, 0)
            FROM StlSettlementLine l
            JOIN StlSettlement s ON s.PKey = l.StlSettlementId
            JOIN BuyDocument d ON d.PKey = l.BuyDocumentId
            WHERE (:borne = 0 OR CAST(s.DocDate AS date) <= :date)
              AND (:borne = 1 OR\s""" + StatutReglement.SQL_COMPTE_DANS_LES_TOTAUX + """
            )
              AND (d.PrjMarketId = :lot OR d.PKey IN (SELECT wo.BuyDocumentId FROM PrjWorkingOut wo WHERE wo.PrjMarketId = :lot))""";

    private final DecomptesProjetService decomptes;
    private final EntityManager em;

    DonneesImpressionLot(DecomptesProjetService decomptes, EntityManager em) {
        this.decomptes = decomptes;
        this.em = em;
    }

    record Prevu(BigDecimal quantite, BigDecimal prix) {
    }

    /** Borne d'un décompte : numéro ≤ n et date ≤ celle du décompte. */
    record Borne(int numero, LocalDate date) {
    }

    List<ArbreDecompte.Groupe> groupes(UUID lot) {
        return em.createQuery("select g from PrjMarketLineGrouping g where g.prjMarketId = :lot order by g.sorting, g.code",
                        PrjMarketLineGrouping.class).setParameter(LOT, lot).getResultList().stream()
                .map(g -> new ArbreDecompte.Groupe(g.getId(), g.getParentId(), g.getCode(), g.getDescription())).toList();
    }

    List<PrjMarketLine> bordereau(UUID lot) {
        return em.createQuery("select ml from PrjMarketLine ml where ml.prjMarketId = :lot order by ml.sorting, ml.code",
                PrjMarketLine.class).setParameter(LOT, lot).getResultList();
    }

    /** Lignes du devis retenu du lot, par code (première rencontrée). */
    Map<String, BuyDocumentLine> devis(UUID lot) {
        Map<String, BuyDocumentLine> devis = new HashMap<>();
        em.createQuery("""
                        select bl from BuyDocumentLine bl, BuyDocument b where bl.buyDocumentId = b.id
                        and b.prjMarketId = :lot and b.docType = 'QUOTE' and b.isSelected = true
                        order by b.code, bl.sorting""", BuyDocumentLine.class)
                .setParameter(LOT, lot).getResultList().forEach(bl -> devis.putIfAbsent(bl.getCode(), bl));
        return devis;
    }

    /** Prévu = ligne de même code du devis retenu du lot, sinon ligne du bordereau (FEATURE-imp3 décision 7). */
    static Prevu prevu(BuyDocumentLine d, PrjMarketLine ml) {
        if (d != null) {
            return new Prevu(d.getQuantity(), prixFodec(remise(d), d.getFodecRatio()));
        }
        return ml == null ? new Prevu(null, null)
                : new Prevu(ml.getQuantity(), prixFodec(ml.getUnitPriceHT(), ml.getFodecRatio()));
    }

    private static BigDecimal prixFodec(BigDecimal prix, BigDecimal fodec) {
        return new CalculDecompte.Ligne(BigDecimal.ONE, prix, fodec, null).ht();
    }

    /** Prix net du devis comme {@code BuyDocumentLineView.UnitPriceHTNet} : remise de la ligne déduite. */
    private static BigDecimal remise(BuyDocumentLine d) {
        return d.getUnitPriceHT() == null ? null
                : d.getUnitPriceHT().multiply(BigDecimal.ONE.subtract(z(d.getDiscountRatio())));
    }

    /**
     * Comparatif du lot (FEATURE-imp6 décision 8) : exécuté = Σ des quantités de tous les décomptes, au prix de la
     * ligne de même code du dernier décompte (0 si absente).
     */
    List<Rang> comparatif(UUID lot) {
        Map<String, BuyDocumentLine> devis = devis(lot);
        Map<UUID, BigDecimal> executees = new HashMap<>();
        em.createQuery("""
                        select l.prjMarketLineId, sum(l.quantity) from PrjWorkingOutLine l, PrjWorkingOut o
                        where l.prjWorkingOutId = o.id and o.prjMarket.id = :lot and l.prjMarketLineId is not null
                        group by l.prjMarketLineId""", Object[].class)
                .setParameter(LOT, lot).getResultList().forEach(r -> executees.put((UUID) r[0], (BigDecimal) r[1]));
        Map<String, BigDecimal> prix = prixDuDernierDecompte(lot);
        List<Ligne> lignes = bordereau(lot).stream().map(ml -> {
            Prevu p = prevu(devis.get(ml.getCode()), ml);
            BigDecimal quantite = z(executees.get(ml.getId()));
            BigDecimal pu = prix.getOrDefault(ml.getCode(), BigDecimal.ZERO);
            return new Ligne(ml.getCode(), ml.getDescription(), ml.getUnity(), null, ml.getQuantity(), BigDecimal.ZERO,
                    quantite, pu, ml.getVatRatio(), pu.multiply(quantite), ml.getPrjMarketLineGroupingId(),
                    p.quantite(), p.prix());
        }).toList();
        return ArbreDecompte.construire(groupes(lot), lignes);
    }

    private Map<String, BigDecimal> prixDuDernierDecompte(UUID lot) {
        Map<String, BigDecimal> prix = new HashMap<>();
        List<UUID> dernier = em.createQuery("select o.id from PrjWorkingOut o where o.prjMarket.id = :lot"
                + " order by o.sorting desc", UUID.class).setParameter(LOT, lot).setMaxResults(1).getResultList();
        if (!dernier.isEmpty()) {
            em.createQuery("select l from PrjWorkingOutLine l where l.prjWorkingOutId = :d order by l.sorting, l.code",
                            PrjWorkingOutLine.class).setParameter("d", dernier.getFirst()).getResultList()
                    .forEach(l -> prix.putIfAbsent(l.getCode(), z(l.getUnitPriceHT())));
        }
        return prix;
    }

    /**
     * Etat des paiements : décomptes non facturés à leur net à payer, puis factures, avoirs financiers et règlements
     * du lot et de ses décomptes ; tri par date, nulles en dernier. {@code borne} nulle = lot entier.
     */
    List<Paiement> paiements(UUID lot, Borne borne) {
        List<Paiement> lignes = new ArrayList<>(decomptes.duLot(lot).stream()
                .filter(d -> d.factureId() == null && (borne == null || (d.numero() != null && d.numero() <= borne.numero())))
                .map(d -> new Paiement(d.dateDocument(), libelle(d.code(), d.notes()), d.netAPayer(), BigDecimal.ZERO))
                .toList());
        List<?> pieces = em.createNativeQuery(PIECES_ET_REGLEMENTS).setParameter(LOT, lot)
                .setParameter("borne", borne == null ? 0 : 1)
                .setParameter("date", borne == null ? LocalDate.EPOCH : borne.date())
                .getResultList();
        pieces.stream().map(Object[].class::cast).forEach(r -> lignes.add(new Paiement(jour(r[0]),
                libelle((String) r[1], (String) r[2]), (BigDecimal) r[3], (BigDecimal) r[4])));
        lignes.sort(Comparator.comparing(Paiement::date, Comparator.nullsLast(Comparator.naturalOrder())));
        return lignes;
    }

    /** Historique du lot ({@code StrHistory.ObjectId}), du plus ancien au plus récent, départage par PKey. */
    List<FicheLot.Historique> historique(UUID lot) {
        List<?> lignes = em.createNativeQuery("""
                        SELECT h.AdmUserDescription, CAST(h.DocDate AS date), h.StrStatusDescription FROM StrHistory h
                        WHERE h.ObjectId = :lot ORDER BY h.DocDate ASC, h.PKey ASC""")
                .setParameter(LOT, lot.toString()).getResultList();
        return lignes.stream().map(Object[].class::cast)
                .map(r -> new FicheLot.Historique((String) r[0], jour(r[1]), (String) r[2])).toList();
    }

    private static LocalDate jour(Object v) {
        return switch (v) {
            case java.sql.Date d -> d.toLocalDate();
            case LocalDate d -> d;
            case null, default -> null;
        };
    }

    private static String libelle(String code, String notes) {
        String libelle = Objects.requireNonNullElse(code, "");
        return notes == null || notes.isBlank() ? libelle : libelle + " " + notes;
    }
}
