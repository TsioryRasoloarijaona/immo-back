package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.CalculDecompte;
import com.tsix.immocrm.domain.projet.CalculDecompte.Precedents;
import com.tsix.immocrm.domain.projet.ControleDecompte;
import com.tsix.immocrm.domain.projet.ControleDecompte.Montant;
import com.tsix.immocrm.dto.projet.AnomalieDto;
import com.tsix.immocrm.dto.projet.ControleDecompteDto;
import com.tsix.immocrm.entities.buy.BuyDocument;
import com.tsix.immocrm.entities.cfg.CfgTier;
import com.tsix.immocrm.utils.TierNomFormatter;
import com.tsix.immocrm.entities.prj.PrjMarket;
import com.tsix.immocrm.entities.prj.PrjMarketLine;
import com.tsix.immocrm.entities.prj.PrjWorkingOut;
import com.tsix.immocrm.entities.prj.PrjWorkingOutLine;
import com.tsix.immocrm.entities.prj.PrjWorkingOutLineExtra;
import com.tsix.immocrm.entities.prj.PrjWorkingOutRetainedLine;
import com.tsix.immocrm.entities.prj.PrjWorkingOutStockLine;
import jakarta.persistence.EntityManager;
import org.hibernate.jpa.HibernateHints;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Chargement groupé, par lots entiers, de tout ce que {@link ControleDecompte} examine (paquets de 1000 : limite des IN). */
@Component
class ChargementControles {

    /** Contrôle d'un décompte et sa date (tri de la liste). */
    record Analyse(LocalDate date, ControleDecompteDto controle) {
    }

    private record Paquet(Map<UUID, List<PrjWorkingOutLine>> lignes, Map<UUID, List<PrjWorkingOutLineExtra>> extras,
                          Map<UUID, List<PrjWorkingOutStockLine>> appros, Map<UUID, List<PrjWorkingOutRetainedLine>> retenues,
                          Map<UUID, ControleDecompte.LigneBordereau> bordereau, Map<UUID, BigDecimal> avances,
                          Map<UUID, FacturesDecomptes.Facture> factures, Set<UUID> partagees, Map<UUID, Integer> derniers,
                          Set<UUID> references) {
        EntreeCalculDecompte.Enfants enfants(UUID id) {
            return new EntreeCalculDecompte.Enfants(lignes.getOrDefault(id, List.of()), extras.getOrDefault(id, List.of()),
                    appros.getOrDefault(id, List.of()), retenues.getOrDefault(id, List.of()));
        }
    }

    private static final int TAILLE = 1000;
    private static final String LOTS = "lots";
    private static final String IDS = "ids";
    private static final String DU_LOT = " e where e.prjWorkingOutId in (select w.id from PrjWorkingOut w"
            + " where w.prjMarket.id in :lots) order by e.sorting";
    private static final String DECOMPTES = """
            select w from PrjWorkingOut w join fetch w.prjMarket m join fetch m.prjProject left join fetch w.cfgTier
            left join fetch m.cfgSupplier left join fetch w.buyDocument where m.id in :lots""";
    private static final String AVANCES = """
            select b.prjMarketId, sum(b.amountTTC) from BuyDocument b where b.referenceType = :type
            and b.prjMarketId in :lots group by b.prjMarketId""";
    private static final String PARTAGEES = """
            select w.buyDocument.id from PrjWorkingOut w where w.buyDocument.id in :ids
            group by w.buyDocument.id having count(w) > 1""";

    private final EntityManager em;
    private final FacturesDecomptes factures;
    private final VerrouDecompte verrou;

    ChargementControles(EntityManager em, FacturesDecomptes factures, VerrouDecompte verrou) {
        this.em = em;
        this.factures = factures;
        this.verrou = verrou;
    }

    List<Analyse> analyser(Collection<UUID> lots) {
        return paquets(lots).stream().flatMap(this::analyserPaquet).toList();
    }

    private Stream<Analyse> analyserPaquet(List<UUID> lots) {
        List<PrjWorkingOut> decomptes = em.createQuery(DECOMPTES, PrjWorkingOut.class).setParameter(LOTS, lots)
                .setHint(HibernateHints.HINT_READ_ONLY, true).getResultList();
        List<UUID> ids = decomptes.stream().map(PrjWorkingOut::getId).toList();
        Map<UUID, List<PrjWorkingOutLine>> lignes = enfants(PrjWorkingOutLine.class, "select e from PrjWorkingOutLine" + DU_LOT,
                PrjWorkingOutLine::getPrjWorkingOutId, lots);
        Map<UUID, FacturesDecomptes.Facture> f = new HashMap<>();
        paquets(ids).forEach(p -> f.putAll(factures.parDecompte(p)));
        Paquet p = new Paquet(lignes,
                enfants(PrjWorkingOutLineExtra.class, "select e from PrjWorkingOutLineExtra" + DU_LOT,
                        PrjWorkingOutLineExtra::getPrjWorkingOutId, lots),
                enfants(PrjWorkingOutStockLine.class, "select e from PrjWorkingOutStockLine" + DU_LOT,
                        PrjWorkingOutStockLine::getPrjWorkingOutId, lots),
                enfants(PrjWorkingOutRetainedLine.class, "select e from PrjWorkingOutRetainedLine" + DU_LOT,
                        PrjWorkingOutRetainedLine::getPrjWorkingOutId, lots),
                bordereau(lignes), avances(lots), f, partagees(decomptes), verrou.derniersNumeros(lots),
                verrou.referencesAchat(lots));
        Map<PrjMarket, List<PrjWorkingOut>> parLot = decomptes.stream()
                .collect(Collectors.groupingBy(PrjWorkingOut::getPrjMarket));
        return parLot.entrySet().stream().flatMap(e -> analyserLot(e.getKey(), e.getValue(), p));
    }

    private Stream<Analyse> analyserLot(PrjMarket m, List<PrjWorkingOut> ws, Paquet p) {
        Map<UUID, ControleDecompte.Decompte> domaine = new HashMap<>();
        ws.forEach(w -> domaine.put(w.getId(), decompte(m, w, ws, p)));
        ControleDecompte.Lot lot = new ControleDecompte.Lot(m.getId(), Boolean.TRUE.equals(m.getExecutedQuantityBasedInsert()),
                m.getWarrantyRatio(), jour(m.getServiceOrderDate()), p.bordereau(), List.copyOf(domaine.values()));
        Integer dernier = p.derniers().get(m.getId());
        return ws.stream().map(w -> new Analyse(jour(w.getDocDate()), new ControleDecompteDto(w.getId(), w.getCode(),
                m.getCode(), m.getPrjProject().getCode(), TierNomFormatter.nom(fournisseur(w, m)),
                w.getBuyDocument() == null ? null : w.getBuyDocument().getCode(),
                VerrouDecompte.motif(w, dernier, p.references().contains(w.getId())) != null,
                ControleDecompte.controler(lot, domaine.get(w.getId()), p.partagees()).stream()
                        .map(AnomalieDto::de).toList())));
    }

    private static ControleDecompte.Decompte decompte(PrjMarket m, PrjWorkingOut w, List<PrjWorkingOut> ws, Paquet p) {
        EntreeCalculDecompte.Enfants e = p.enfants(w.getId());
        CalculDecompte.Resultat r = CalculDecompte.calculer(
                EntreeCalculDecompte.de(w, e, precedents(w, ws), p.avances().get(m.getId())));
        CfgTier tiers = fournisseur(w, m);
        return new ControleDecompte.Decompte(w.getId(), w.getSorting(), jour(w.getDocDate()),
                Boolean.TRUE.equals(w.getFinalWorkingOut()), tiers == null ? null : tiers.getId(), w.getAmountToPay(), w.getAmountTTC(), w.getWarrantyAmount(),
                retenueManuelle(w), e.lignes().stream().map(ChargementControles::ligne).toList(),
                e.extras().stream().map(x -> new ControleDecompte.Extra(x.getId(), x.getDescription(), x.getQuantity(),
                        x.getUnitPriceHT(), x.getVatRatio(), x.getFodecRatio())).toList(),
                montants(w, r), facture(w.getBuyDocument(), p.factures().get(w.getId())));
    }

    private static List<Montant> montants(PrjWorkingOut w, CalculDecompte.Resultat r) {
        return List.of(new Montant("Montant HT", r.ht(), w.getAmountHT()),
                new Montant("TVA", r.tva(), w.getAmountVat()),
                new Montant("Montant TTC", r.ttc(), w.getAmountTTC()),
                new Montant("Travaux supplémentaires", r.extras(), w.getExtraAmount()),
                new Montant("Approvisionnement à payer", r.approvisionnementAPayer(), w.getStockAmountToPay()),
                new Montant("Fluctuations à payer", r.fluctuationsAPayer(), w.getFluctuationsToPay()),
                new Montant("Retenue de garantie", r.garantie().montant(), w.getWarrantyAmount()),
                new Montant("Avance déduite", r.avance().montant(), w.getAdvanceAmount()),
                new Montant("Prorata", r.prorata().montant(), w.getProportionAmount()),
                new Montant("Assurance DEC", r.dec().montant(), w.getInsuranceDECAmount()),
                new Montant("Assurance TRC", r.trc().montant(), w.getInsuranceTRCAmount()),
                new Montant("Retenues non remboursables", r.nonRemboursables(), w.getNonRefundableRetainer()),
                new Montant("Net à payer", r.netAPayer(), w.getAmountToPay()));
    }

    private static ControleDecompte.Ligne ligne(PrjWorkingOutLine l) {
        return new ControleDecompte.Ligne(l.getId(), l.getDescription(), l.getPrjMarketLineId(), l.getQuantity(),
                l.getQuantityOld(), l.getQuantityOrigin(), l.getCoefficient(), l.getUnitPriceHT(), l.getVatRatio(),
                l.getFodecRatio());
    }

    private static ControleDecompte.Facture facture(BuyDocument b, FacturesDecomptes.Facture f) {
        if (b == null) {
            return null;
        }
        return new ControleDecompte.Facture(b.getId(), b.getCode(), b.getCfgTierId(), b.getAmountToPay(), b.getAmountRegul(),
                f == null ? null : f.solde().montantRegle());
    }

    private static boolean retenueManuelle(PrjWorkingOut w) {
        return Stream.of(w.getAdvanceBasedOnAmount(), w.getWarrantyBasedOnAmount(), w.getProrataBasedOnAmount(),
                w.getDecBasedOnAmount(), w.getTrcBasedOnAmount()).anyMatch(Boolean.TRUE::equals);
    }

    /** Σ des décomptes du lot de numéro strictement inférieur, comme {@link DonneesDecompte#precedents}. */
    private static Precedents precedents(PrjWorkingOut w, List<PrjWorkingOut> ws) {
        Integer n = w.getSorting();
        List<PrjWorkingOut> avant = n == null ? List.of()
                : ws.stream().filter(o -> o.getSorting() != null && o.getSorting() < n).toList();
        if (avant.isEmpty()) {
            return Precedents.AUCUN;
        }
        return new Precedents(somme(avant, PrjWorkingOut::getAmountTTC), somme(avant, PrjWorkingOut::getAdvanceAmount),
                somme(avant, PrjWorkingOut::getWarrantyAmount), somme(avant, PrjWorkingOut::getProportionAmount),
                somme(avant, PrjWorkingOut::getInsuranceDECAmount), somme(avant, PrjWorkingOut::getInsuranceTRCAmount),
                avant.stream().map(o -> z(o.getWarrantyAmount()).add(z(o.getProportionAmount()))
                        .add(z(o.getInsuranceDECAmount())).add(z(o.getInsuranceTRCAmount())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** Σ des valeurs non nulles, null si toutes le sont (SUM SQL). */
    private static BigDecimal somme(List<PrjWorkingOut> ws, Function<PrjWorkingOut, BigDecimal> f) {
        return ws.stream().map(f).filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null);
    }

    private <T> Map<UUID, List<T>> enfants(Class<T> classe, String jpql, Function<T, UUID> parent, List<UUID> lots) {
        return em.createQuery(jpql, classe).setParameter(LOTS, lots).setHint(HibernateHints.HINT_READ_ONLY, true)
                .getResultStream()
                .collect(Collectors.groupingBy(parent));
    }

    private Map<UUID, ControleDecompte.LigneBordereau> bordereau(Map<UUID, List<PrjWorkingOutLine>> lignes) {
        Set<UUID> ids = lignes.values().stream().flatMap(List::stream).map(PrjWorkingOutLine::getPrjMarketLineId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, ControleDecompte.LigneBordereau> r = new HashMap<>();
        for (List<UUID> p : paquets(ids)) {
            em.createQuery("select l from PrjMarketLine l where l.id in :ids", PrjMarketLine.class).setParameter(IDS, p)
                    .setHint(HibernateHints.HINT_READ_ONLY, true).getResultStream().forEach(l -> r.put(l.getId(), new ControleDecompte.LigneBordereau(l.getId(),
                            l.getPrjMarketId(), l.getQuantity(), l.getUnitPriceHT(), l.getVatRatio(), l.getFodecRatio())));
        }
        return r;
    }

    private Map<UUID, BigDecimal> avances(List<UUID> lots) {
        Map<UUID, BigDecimal> r = new HashMap<>();
        em.createQuery(AVANCES, Object[].class).setParameter("type", DonneesDecompte.AVANCE_MARCHE).setParameter(LOTS, lots)
                .getResultStream().forEach(o -> r.put((UUID) o[0], (BigDecimal) o[1]));
        return r;
    }

    /** Factures rattachées à plusieurs décomptes, comptées sur toute la base (pas seulement les lots chargés). */
    private Set<UUID> partagees(List<PrjWorkingOut> decomptes) {
        Set<UUID> ids = decomptes.stream().map(PrjWorkingOut::getBuyDocument).filter(Objects::nonNull)
                .map(BuyDocument::getId).collect(Collectors.toSet());
        Set<UUID> r = new HashSet<>();
        for (List<UUID> p : paquets(ids)) {
            r.addAll(em.createQuery(PARTAGEES, UUID.class).setParameter(IDS, p).getResultList());
        }
        return r;
    }

    private static CfgTier fournisseur(PrjWorkingOut w, PrjMarket m) {
        return w.getCfgTier() != null ? w.getCfgTier() : m.getCfgSupplier();
    }

    private static LocalDate jour(java.time.LocalDateTime t) {
        return t == null ? null : t.toLocalDate();
    }

    private static List<List<UUID>> paquets(Collection<UUID> ids) {
        List<UUID> tous = new ArrayList<>(ids);
        List<List<UUID>> r = new ArrayList<>();
        for (int i = 0; i < tous.size(); i += TAILLE) {
            r.add(tous.subList(i, Math.min(i + TAILLE, tous.size())));
        }
        return r;
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
