package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.CalculDecompte;
import com.tsix.immocrm.domain.projet.CumulsDecompte;
import com.tsix.immocrm.dto.projet.DecompteDetailDto;
import com.tsix.immocrm.entities.buy.BuyDocumentLine;
import com.tsix.immocrm.entities.prj.PrjMarket;
import com.tsix.immocrm.entities.prj.PrjMarketLine;
import com.tsix.immocrm.entities.prj.PrjMarketLineGrouping;
import com.tsix.immocrm.entities.prj.PrjWorkingOut;
import com.tsix.immocrm.entities.prj.PrjWorkingOutLine;
import com.tsix.immocrm.services.projet.ImpressionDecompte.EnTete;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Ligne;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Paiement;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Retenues;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

import static com.tsix.immocrm.services.projet.ImpressionDecompte.z;

/** Lecture d'un décompte pour ses impressions : mêmes refus que la fiche (404 hors périmètre). */
@Service
@Transactional(readOnly = true)
public class LectureImpressionDecompte {

    private static final String LOT = "lot";
    // Mêmes branches que BuyBalanceSheetView ; un décompte facturé y figure par sa facture (FEATURE-imp3 R4 §8).
    private static final String PIECES_ET_REGLEMENTS = """
            SELECT CAST(d.DocDate AS date), COALESCE(d.Description, d.Code), d.Notes,
                   IIF(d.DocType = 'REFUND', 0, d.AmountToPay), IIF(d.DocType = 'REFUND', d.AmountToPay, 0)
            FROM BuyDocument d
            WHERE CAST(d.DocDate AS date) <= :date
              AND (d.PrjMarketId = :lot OR d.PKey IN (SELECT wo.BuyDocumentId FROM PrjWorkingOut wo WHERE wo.PrjMarketId = :lot))
              AND (d.ReferenceType IN ('MARKET_ADVANCE', 'MARKET_WARRANTY', 'WORKINGOUT_ADVANCE', 'ORDER_ADVANCE')
                   OR d.DocType = 'INVOICE' OR (d.DocType = 'REFUND' AND d.IsFinancialRefund = 1))
            UNION ALL
            SELECT CAST(s.DocDate AS date), COALESCE(s.Description, s.Code), d.Notes,
                   IIF(s.IsCredit = 1, l.Amount, 0), IIF(s.IsCredit = 0, l.Amount, 0)
            FROM StlSettlementLine l
            JOIN StlSettlement s ON s.PKey = l.StlSettlementId
            JOIN BuyDocument d ON d.PKey = l.BuyDocumentId
            WHERE CAST(s.DocDate AS date) <= :date
              AND (d.PrjMarketId = :lot OR d.PKey IN (SELECT wo.BuyDocumentId FROM PrjWorkingOut wo WHERE wo.PrjMarketId = :lot))""";

    private final DecomptesProjetService decomptes;
    private final AvancementDecomptes avancement;
    private final MontantsListeLots montants;
    private final DonneesDecompte donnees;
    private final EntityManager em;
    private final Clock clock;

    LectureImpressionDecompte(DecomptesProjetService decomptes, AvancementDecomptes avancement, MontantsListeLots montants,
                              DonneesDecompte donnees, EntityManager em, Clock clock) {
        this.decomptes = decomptes;
        this.avancement = avancement;
        this.montants = montants;
        this.donnees = donnees;
        this.em = em;
        this.clock = clock;
    }

    public void verifierVisible(UUID id) {
        decomptes.visible(id);
    }

    public ImpressionDecompte lire(UUID id) {
        DecompteDetailDto fiche = decomptes.decompte(id);
        PrjWorkingOut w = decomptes.visible(id);
        PrjMarket lot = w.getPrjMarket();
        int numero = Objects.requireNonNullElse(w.getSorting(), 0);
        List<PrjWorkingOut> precedents = em.createQuery("select o from PrjWorkingOut o where o.prjMarket.id = :lot"
                        + " and o.sorting <= :numero", PrjWorkingOut.class)
                .setParameter(LOT, lot.getId()).setParameter("numero", numero).getResultList();
        Map<UUID, AvancementDecomptes.Avancement> avancements = avancement.parDecompte(List.of(lot.getId()));
        List<CumulsDecompte.Decompte> duLot = precedents.stream().map(o -> new CumulsDecompte.Decompte(o.getSorting(),
                o.getAmountTTC(), o.getWarrantyAmount(), o.getInsuranceDECAmount(), o.getInsuranceTRCAmount(),
                o.getProportionAmount(), o.getExtraAmount(), lignesHT(avancements, o.getId()))).toList();
        BigDecimal base = avancements.values().stream().map(AvancementDecomptes.Avancement::baseMarcheHT).findFirst()
                .orElse(BigDecimal.ZERO);
        CumulsDecompte cumuls = CumulsDecompte.calculer(duLot, numero, lot.getDefaultVat(), base);
        var p = lot.getPrjProject();
        EnTete entete = new EnTete(p.getCfgCompany() == null ? null : p.getCfgCompany().getDescription(),
                p.getDescription(), w.getDescription());
        List<ArbreDecompte.Groupe> groupes = groupes(lot.getId());
        Lignes lignes = lignes(id, lot.getId(), numero);
        return new ImpressionDecompte(fiche, entete,
                Objects.requireNonNull(montants.calculer(List.of(lot)).get(lot.getId())).general().marche(), cumuls,
                new Retenues(somme(duLot, CumulsDecompte.Decompte::dec), somme(duLot, CumulsDecompte.Decompte::trc),
                        somme(duLot, CumulsDecompte.Decompte::prorata)),
                ArbreDecompte.construire(groupes, lignes.decompte()), paiements(lot.getId(), numero,
                        w.getDocDate() == null ? LocalDate.now(clock) : w.getDocDate().toLocalDate()),
                lot.getDefaultVat(), ArbreDecompte.construire(groupes, lignes.comparatif()));
    }

    private static BigDecimal lignesHT(Map<UUID, AvancementDecomptes.Avancement> avancements, UUID decompte) {
        AvancementDecomptes.Avancement a = avancements.get(decompte);
        return a == null ? BigDecimal.ZERO : a.lignesHT();
    }

    private List<ArbreDecompte.Groupe> groupes(UUID lot) {
        return em.createQuery("select g from PrjMarketLineGrouping g where g.prjMarketId = :lot order by g.sorting, g.code",
                        PrjMarketLineGrouping.class).setParameter(LOT, lot).getResultList().stream()
                .map(g -> new ArbreDecompte.Groupe(g.getId(), g.getParentId(), g.getCode(), g.getDescription())).toList();
    }

    /** Lignes du décompte, et celles du comparatif : une par ligne du bordereau du lot, exécuté 0 sans ligne de décompte. */
    private record Lignes(List<Ligne> decompte, List<Ligne> comparatif) {
    }

    private record Prevu(BigDecimal quantite, BigDecimal prix) {
    }

    /** Prévu = ligne de même code du devis retenu du lot, sinon ligne du bordereau (décision 7). */
    private Lignes lignes(UUID decompte, UUID lot, int numero) {
        Map<String, BuyDocumentLine> devis = new HashMap<>();
        em.createQuery("""
                        select bl from BuyDocumentLine bl, BuyDocument b where bl.buyDocumentId = b.id
                        and b.prjMarketId = :lot and b.docType = 'QUOTE' and b.isSelected = true
                        order by b.code, bl.sorting""", BuyDocumentLine.class)
                .setParameter(LOT, lot).getResultList().forEach(bl -> devis.putIfAbsent(bl.getCode(), bl));
        List<PrjMarketLine> marche = em.createQuery("select ml from PrjMarketLine ml where ml.prjMarketId = :lot"
                + " order by ml.sorting, ml.code", PrjMarketLine.class).setParameter(LOT, lot).getResultList();
        Map<UUID, PrjMarketLine> parId = new HashMap<>();
        marche.forEach(ml -> parId.put(ml.getId(), ml));
        Map<UUID, Ligne> executees = new HashMap<>();
        List<Ligne> duDecompte = new ArrayList<>();
        Map<UUID, BigDecimal> anterieures = donnees.quantitesAnterieures(lot, numero);
        for (PrjWorkingOutLine l : em.createQuery("select l from PrjWorkingOutLine l where l.prjWorkingOutId = :d"
                + " order by l.sorting, l.code", PrjWorkingOutLine.class).setParameter("d", decompte).getResultList()) {
            PrjMarketLine ml = l.getPrjMarketLineId() == null ? null : parId.get(l.getPrjMarketLineId());
            Prevu p = prevu(devis.get(l.getCode()), ml);
            BigDecimal cumulee = z(l.getQuantityOld()).add(z(l.getQuantity()));
            Ligne ligne = new Ligne(l.getCode(), l.getDescription(), l.getUnity(), l.getCoefficient(),
                    ml == null ? null : ml.getQuantity(), l.getQuantityOld(), l.getQuantity(), l.getUnitPriceHT(),
                    l.getVatRatio(), new CalculDecompte.Ligne(cumulee, l.getUnitPriceHT(), l.getFodecRatio(), null).ht(),
                    ml == null ? null : ml.getPrjMarketLineGroupingId(), p.quantite(), p.prix());
            duDecompte.add(ligne);
            if (ml != null) {
                executees.putIfAbsent(ml.getId(), ligne);
            }
        }
        // PROC_PrjWorkingOutLineCumulated (branche LINE) : ligne exécutée avant n mais absente du décompte n, période 0.
        for (PrjMarketLine ml : marche) {
            BigDecimal avant = z(anterieures.get(ml.getId()));
            if (!executees.containsKey(ml.getId()) && avant.signum() != 0) {
                Ligne ligne = duBordereau(ml, prevu(devis.get(ml.getCode()), ml), avant);
                duDecompte.add(ligne);
                executees.put(ml.getId(), ligne);
            }
        }
        List<Ligne> comparatif = marche.stream().map(ml -> {
            Ligne faite = executees.get(ml.getId());
            return faite != null ? faite : duBordereau(ml, prevu(devis.get(ml.getCode()), ml), BigDecimal.ZERO);
        }).toList();
        return new Lignes(duDecompte, comparatif);
    }

    private static Ligne duBordereau(PrjMarketLine ml, Prevu p, BigDecimal anterieure) {
        BigDecimal ht = anterieure.signum() == 0 ? BigDecimal.ZERO
                : new CalculDecompte.Ligne(anterieure, ml.getUnitPriceHT(), ml.getFodecRatio(), null).ht();
        return new Ligne(ml.getCode(), ml.getDescription(), ml.getUnity(), null, ml.getQuantity(), anterieure,
                BigDecimal.ZERO, ml.getUnitPriceHT(), ml.getVatRatio(), ht, ml.getPrjMarketLineGroupingId(),
                p.quantite(), p.prix());
    }

    private static Prevu prevu(BuyDocumentLine d, PrjMarketLine ml) {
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
     * Etat des paiements (vue OMRAN {@code BuyBalanceSheetView}) : décomptes non facturés de numéro ≤ n à leur net à
     * payer ; pièces d'avance, factures, avoirs financiers et règlements du lot et de ses décomptes, datés ≤ décompte.
     */
    private List<Paiement> paiements(UUID lot, int numero, LocalDate date) {
        List<Paiement> lignes = new ArrayList<>(decomptes.duLot(lot).stream()
                .filter(d -> d.factureId() == null && d.numero() != null && d.numero() <= numero)
                .map(d -> new Paiement(d.dateDocument(), libelle(d.code(), d.notes()), d.netAPayer(), BigDecimal.ZERO))
                .toList());
        List<?> pieces = em.createNativeQuery(PIECES_ET_REGLEMENTS).setParameter(LOT, lot).setParameter("date", date)
                .getResultList();
        pieces.stream().map(Object[].class::cast).forEach(r -> lignes.add(new Paiement(jour(r[0]),
                libelle((String) r[1], (String) r[2]), (BigDecimal) r[3], (BigDecimal) r[4])));
        lignes.sort(Comparator.comparing(Paiement::date, Comparator.nullsLast(Comparator.naturalOrder())));
        return lignes;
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

    private static BigDecimal somme(List<CumulsDecompte.Decompte> duLot, Function<CumulsDecompte.Decompte, BigDecimal> v) {
        return duLot.stream().map(v).map(ImpressionDecompte::z).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
