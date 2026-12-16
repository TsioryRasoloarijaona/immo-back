package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.CalculDecompte;
import com.tsix.immocrm.domain.projet.CumulsDecompte;
import com.tsix.immocrm.dto.projet.DecompteDetailDto;
import com.tsix.immocrm.dto.projet.DecompteListItemDto;
import com.tsix.immocrm.entities.buy.BuyDocumentLine;
import com.tsix.immocrm.entities.prj.PrjMarket;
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

    private final DecomptesProjetService decomptes;
    private final AvancementDecomptes avancement;
    private final MontantsListeLots montants;
    private final EntityManager em;

    LectureImpressionDecompte(DecomptesProjetService decomptes, AvancementDecomptes avancement, MontantsListeLots montants,
                              EntityManager em) {
        this.decomptes = decomptes;
        this.avancement = avancement;
        this.montants = montants;
        this.em = em;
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
        return new ImpressionDecompte(fiche, entete,
                Objects.requireNonNull(montants.calculer(List.of(lot)).get(lot.getId())).general().marche(), cumuls,
                new Retenues(somme(duLot, CumulsDecompte.Decompte::dec), somme(duLot, CumulsDecompte.Decompte::trc),
                        somme(duLot, CumulsDecompte.Decompte::prorata)),
                ArbreDecompte.construire(groupes(lot.getId()), lignes(id, lot.getId())), paiements(lot.getId(), numero),
                lot.getDefaultVat());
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

    /** Prévu = ligne de même code du devis retenu du lot, sinon ligne du bordereau (décision 7). */
    private List<Ligne> lignes(UUID decompte, UUID lot) {
        Map<String, BuyDocumentLine> devis = new HashMap<>();
        em.createQuery("""
                        select bl from BuyDocumentLine bl, BuyDocument b where bl.buyDocumentId = b.id
                        and b.prjMarketId = :lot and b.docType = 'QUOTE' and b.isSelected = true
                        order by b.code, bl.sorting""", BuyDocumentLine.class)
                .setParameter(LOT, lot).getResultList().forEach(bl -> devis.putIfAbsent(bl.getCode(), bl));
        return em.createQuery("""
                        select l, ml.quantity, ml.unitPriceHT, ml.fodecRatio, ml.prjMarketLineGroupingId
                        from PrjWorkingOutLine l left join PrjMarketLine ml on ml.id = l.prjMarketLineId
                        where l.prjWorkingOutId = :d order by l.sorting, l.code""", Object[].class)
                .setParameter("d", decompte).getResultList().stream().map(r -> {
                    PrjWorkingOutLine l = (PrjWorkingOutLine) r[0];
                    BigDecimal cumulee = z(l.getQuantityOld()).add(z(l.getQuantity()));
                    BuyDocumentLine d = devis.get(l.getCode());
                    BigDecimal quantitePrevue = d == null ? (BigDecimal) r[1] : d.getQuantity();
                    BigDecimal prixPrevu = d == null ? prixFodec((BigDecimal) r[2], (BigDecimal) r[3])
                            : prixFodec(d.getUnitPriceHT(), d.getFodecRatio());
                    return new Ligne(l.getCode(), l.getDescription(), l.getUnity(), l.getCoefficient(), (BigDecimal) r[1],
                            l.getQuantityOld(), l.getQuantity(), l.getUnitPriceHT(), l.getVatRatio(),
                            new CalculDecompte.Ligne(cumulee, l.getUnitPriceHT(), l.getFodecRatio(), null).ht(),
                            (UUID) r[4], quantitePrevue, prixPrevu);
                }).toList();
    }

    private static BigDecimal prixFodec(BigDecimal prix, BigDecimal fodec) {
        return new CalculDecompte.Ligne(BigDecimal.ONE, prix, fodec, null).ht();
    }

    /** Décomptes du lot de numéro ≤ n : à payer (AmountToPay) et réglé sur leur facture. */
    private List<Paiement> paiements(UUID lot, int numero) {
        return decomptes.duLot(lot).stream().filter(d -> d.numero() != null && d.numero() <= numero)
                .map(d -> new Paiement(d.dateDocument(), libelle(d), d.netAPayer(), d.montantRegle())).toList();
    }

    private static String libelle(DecompteListItemDto d) {
        String code = Objects.requireNonNullElse(d.code(), "");
        return d.notes() == null || d.notes().isBlank() ? code : code + " " + d.notes();
    }

    private static BigDecimal somme(List<CumulsDecompte.Decompte> duLot, Function<CumulsDecompte.Decompte, BigDecimal> v) {
        return duLot.stream().map(v).map(ImpressionDecompte::z).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
