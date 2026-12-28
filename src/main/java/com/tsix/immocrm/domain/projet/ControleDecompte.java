package com.tsix.immocrm.domain.projet;

import com.tsix.immocrm.domain.achat.SoldeDocumentAchat;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Contrôles d'un décompte sur ses valeurs enregistrées et celles de son lot, sans base (FEATURE-mcp-decomptes.md, lot A).
 * Un terme null vaut 0.
 */
public final class ControleDecompte {

    private static final BigDecimal TOLERANCE_MONTANT = new BigDecimal("0.05");
    private static final BigDecimal TOLERANCE_QUANTITE = new BigDecimal("0.001");
    private static final BigDecimal TOLERANCE_RG = BigDecimal.ONE;
    private static final BigDecimal TOLERANCE_PRIX = new BigDecimal("0.005");
    private static final BigDecimal TOLERANCE_TAUX = new BigDecimal("0.00001");
    private static final BigDecimal TVA_USUELLE = new BigDecimal("0.2");

    private ControleDecompte() {
    }

    public enum Gravite { ERREUR, A_VERIFIER }

    public enum Code {
        QUANTITE_ANTERIEURE(Gravite.ERREUR), QUANTITE_PERIODE(Gravite.ERREUR), MONTANT(Gravite.ERREUR),
        LIGNE_BORDEREAU(Gravite.ERREUR), ORDRE(Gravite.ERREUR), FACTURE_DIFFERENTE(Gravite.ERREUR),
        TROP_REGLE(Gravite.ERREUR), DEPASSEMENT_MARCHE(Gravite.A_VERIFIER), QUANTITE_NEGATIVE(Gravite.A_VERIFIER),
        PRIX_DIFFERENT(Gravite.A_VERIFIER), RG_CUMULEE(Gravite.A_VERIFIER), RETENUE_MANUELLE(Gravite.A_VERIFIER),
        NET_NEGATIF(Gravite.A_VERIFIER), NET_SANS_DETAIL(Gravite.A_VERIFIER), DECOMPTE_VIDE(Gravite.A_VERIFIER),
        REGULARISATION(Gravite.A_VERIFIER), NON_FACTURE(Gravite.A_VERIFIER), TVA_INHABITUELLE(Gravite.A_VERIFIER),
        EXTRA_REPETE(Gravite.A_VERIFIER);

        private final Gravite gravite;

        Code(Gravite gravite) {
            this.gravite = gravite;
        }

        public Gravite gravite() {
            return gravite;
        }
    }

    public record Anomalie(Code code, String libelle, UUID ligneId, String ligneDesignation, BigDecimal attendu,
                           BigDecimal enregistre, BigDecimal ecart, BigDecimal impactHT) {
    }

    /** Ligne du bordereau (de n'importe quel lot : une ligne de décompte peut viser celui d'un autre lot). */
    public record LigneBordereau(UUID id, UUID lotId, BigDecimal quantite, BigDecimal prixHT, BigDecimal tva,
                                 BigDecimal fodec) {
    }

    /** {@code saisie} = quantité tapée, {@code ancienne} = quantité antérieure enregistrée, {@code quantite} = période. */
    public record Ligne(UUID id, String designation, UUID ligneBordereauId, BigDecimal quantite, BigDecimal ancienne,
                        BigDecimal saisie, BigDecimal coefficient, BigDecimal prixHT, BigDecimal tva, BigDecimal fodec) {
        CalculDecompte.Ligne chiffre() {
            return new CalculDecompte.Ligne(quantite, prixHT, fodec, tva);
        }
    }

    public record Extra(UUID id, String designation, BigDecimal quantite, BigDecimal prixHT, BigDecimal tva,
                        BigDecimal fodec) {
        CalculDecompte.Ligne chiffre() {
            return new CalculDecompte.Ligne(quantite, prixHT, fodec, tva);
        }
    }

    /** {@code net} = net de la facture, {@code regle} = réglé hors règlements annulés. */
    public record Facture(UUID id, String code, UUID tiersId, BigDecimal net, BigDecimal regularisation, BigDecimal regle) {
    }

    /** Montant enregistré et montant recalculé, sous un libellé lisible. */
    public record Montant(String libelle, BigDecimal attendu, BigDecimal enregistre) {
    }

    public record Decompte(UUID id, Integer numero, LocalDate date, boolean estFinal, UUID tiersId, BigDecimal net,
                           BigDecimal ttc, BigDecimal garantie, boolean retenueManuelle, List<Ligne> lignes,
                           List<Extra> extras, List<Montant> montants, Facture facture) {
    }

    /** Tous les décomptes du lot ; {@code bordereau} par id de ligne. */
    public record Lot(UUID id, boolean saisieExecutee, BigDecimal tauxGarantie, LocalDate ordreService,
                      Map<UUID, LigneBordereau> bordereau, List<Decompte> decomptes) {
    }

    /** Anomalies du décompte {@code d} de {@code lot}, ERREUR d'abord ; {@code facturesPartagees} = factures de plusieurs décomptes. */
    public static List<Anomalie> controler(Lot lot, Decompte d, Set<UUID> facturesPartagees) {
        List<Anomalie> a = new ArrayList<>();
        quantitesAnterieures(lot, d, a);
        quantitesPeriode(lot, d, a);
        montants(d, a);
        lignesBordereau(lot, d, a);
        ordre(lot, d, a);
        facture(d, facturesPartagees, a);
        depassements(lot, d, a);
        quantitesNegatives(d, a);
        prix(lot, d, a);
        garantieCumulee(lot, d, a);
        detail(d, a);
        nonFacture(lot, d, a);
        tva(d, a);
        extrasRepetes(lot, d, a);
        a.sort(Comparator.comparing(x -> x.code().gravite()));
        return a;
    }

    static void quantitesAnterieures(Lot lot, Decompte d, List<Anomalie> a) {
        Map<UUID, BigDecimal> anterieures = new HashMap<>();
        avant(lot, d).flatMap(p -> p.lignes().stream()).filter(l -> l.ligneBordereauId() != null)
                .forEach(l -> anterieures.merge(l.ligneBordereauId(), z(l.quantite()), BigDecimal::add));
        for (Ligne l : d.lignes()) {
            if (l.ligneBordereauId() == null) {
                continue;
            }
            BigDecimal attendu = anterieures.getOrDefault(l.ligneBordereauId(), BigDecimal.ZERO);
            if (depasse(z(l.ancienne()), attendu, TOLERANCE_QUANTITE)) {
                a.add(ligne(Code.QUANTITE_ANTERIEURE, "Quantité antérieure différente du cumul des décomptes précédents",
                        l, attendu, z(l.ancienne())));
            }
        }
    }

    static void quantitesPeriode(Lot lot, Decompte d, List<Anomalie> a) {
        for (Ligne l : d.lignes()) {
            BigDecimal attendu = CalculDecompte.quantitePeriode(lot.saisieExecutee(), l.saisie(), l.ancienne(), l.coefficient());
            if (depasse(z(l.quantite()), attendu, TOLERANCE_QUANTITE)) {
                a.add(ligne(Code.QUANTITE_PERIODE, "Quantité de la période incohérente avec la quantité saisie et le coefficient",
                        l, attendu, z(l.quantite())));
            }
        }
    }

    static void montants(Decompte d, List<Anomalie> a) {
        for (Montant m : d.montants()) {
            if (depasse(z(m.enregistre()), z(m.attendu()), TOLERANCE_MONTANT)) {
                a.add(valeur(Code.MONTANT, "Écart avec le recalcul : " + m.libelle(), z(m.attendu()), z(m.enregistre())));
            }
        }
    }

    static void lignesBordereau(Lot lot, Decompte d, List<Anomalie> a) {
        Set<UUID> vues = new HashSet<>();
        UUID lotId = lot.id();
        for (Ligne l : d.lignes()) {
            UUID b = l.ligneBordereauId();
            if (b == null) {
                continue;
            }
            LigneBordereau lb = lot.bordereau().get(b);
            if (lb == null || !Objects.equals(lb.lotId(), lotId)) {
                a.add(ligne(Code.LIGNE_BORDEREAU, "Ligne qui n'appartient pas au bordereau du lot", l, null, null));
            } else if (!vues.add(b)) {
                a.add(ligne(Code.LIGNE_BORDEREAU, "Ligne du bordereau reprise plusieurs fois dans le décompte", l, null, null));
            }
        }
    }

    static void ordre(Lot lot, Decompte d, List<Anomalie> a) {
        Integer n = d.numero();
        if (n == null) {
            return;
        }
        List<Decompte> autres = lot.decomptes().stream().filter(o -> !o.id().equals(d.id()) && o.numero() != null).toList();
        if (autres.stream().anyMatch(o -> o.numero().equals(n))) {
            a.add(simple(Code.ORDRE, "Numéro de décompte en double dans le lot"));
        }
        if (n != 1 && autres.stream().noneMatch(o -> o.numero() == n - 1)) {
            a.add(simple(Code.ORDRE, n < 1 ? "Le premier décompte du lot doit porter le numéro 1"
                    : "Numéro sans décompte précédent dans le lot (trou dans la numérotation)"));
        }
        autres.stream().filter(o -> o.numero() < n).max(Comparator.comparing(Decompte::numero))
                .filter(p -> p.date() != null && d.date() != null && d.date().isBefore(p.date()))
                .ifPresent(p -> a.add(simple(Code.ORDRE, "Date antérieure à celle du décompte précédent")));
        if (d.date() != null && lot.ordreService() != null && d.date().isBefore(lot.ordreService())) {
            a.add(simple(Code.ORDRE, "Date antérieure à l'ordre de service du lot"));
        }
        if (d.estFinal() && autres.stream().anyMatch(o -> o.numero() > n)) {
            a.add(simple(Code.ORDRE, "Décompte final suivi d'un autre décompte"));
        }
    }

    static void facture(Decompte d, Set<UUID> facturesPartagees, List<Anomalie> a) {
        Facture f = d.facture();
        if (f == null) {
            return;
        }
        BigDecimal factureNette = z(f.net()).subtract(z(f.regularisation()));
        if (depasse(factureNette, z(d.net()), TOLERANCE_MONTANT)) {
            a.add(valeur(Code.FACTURE_DIFFERENTE, "Net de la facture (hors régularisation) différent du net du décompte",
                    z(d.net()), factureNette));
        }
        if (f.tiersId() != null && d.tiersId() != null && !f.tiersId().equals(d.tiersId())) {
            a.add(simple(Code.FACTURE_DIFFERENTE, "Facture d'un autre fournisseur que le décompte"));
        }
        if (facturesPartagees.contains(f.id())) {
            a.add(simple(Code.FACTURE_DIFFERENTE, "Même facture rattachée à plusieurs décomptes"));
        }
        if (SoldeDocumentAchat.de(f.net(), f.regle()).tropRegle()) {
            a.add(valeur(Code.TROP_REGLE, "Facture réglée au-delà de son net", z(f.net()), z(f.regle())));
        }
        if (z(f.regularisation()).abs().compareTo(BigDecimal.ONE) > 0) {
            a.add(valeur(Code.REGULARISATION, "Régularisation portée sur la facture", null, f.regularisation()));
        }
    }

    static void depassements(Lot lot, Decompte d, List<Anomalie> a) {
        for (Ligne l : d.lignes()) {
            LigneBordereau lb = duLot(lot, l);
            BigDecimal periode = z(l.quantite());
            if (lb == null || periode.signum() == 0 || z(lb.quantite()).signum() == 0) {
                continue;
            }
            BigDecimal cumul = z(l.ancienne()).add(periode);
            BigDecimal exces = cumul.subtract(z(lb.quantite()));
            if (exces.compareTo(TOLERANCE_QUANTITE) > 0) {
                a.add(new Anomalie(Code.DEPASSEMENT_MARCHE, "Cumul exécuté au-delà de la quantité du marché", l.id(),
                        l.designation(), z(lb.quantite()), cumul, exces, periode.min(exces).multiply(z(l.prixHT()))));
            }
        }
    }

    static void quantitesNegatives(Decompte d, List<Anomalie> a) {
        d.lignes().stream().filter(l -> z(l.quantite()).signum() < 0).forEach(l -> a.add(ligne(Code.QUANTITE_NEGATIVE,
                "Quantité de la période négative (correction d'un décompte précédent ?)", l, null, l.quantite())));
    }

    static void prix(Lot lot, Decompte d, List<Anomalie> a) {
        for (Ligne l : d.lignes()) {
            LigneBordereau lb = duLot(lot, l);
            if (lb == null || z(l.quantite()).signum() == 0) {
                continue;
            }
            ecartPrix(a, l, "Prix unitaire HT différent du bordereau", lb.prixHT(), l.prixHT(), TOLERANCE_PRIX);
            ecartPrix(a, l, "Taux de TVA différent du bordereau", lb.tva(), l.tva(), TOLERANCE_TAUX);
            ecartPrix(a, l, "Taux FODEC différent du bordereau", lb.fodec(), l.fodec(), TOLERANCE_TAUX);
        }
    }

    /** Ligne de bordereau de la ligne, null si libre ou d'un autre lot (signalée par LIGNE_BORDEREAU seule). */
    private static LigneBordereau duLot(Lot lot, Ligne l) {
        LigneBordereau lb = l.ligneBordereauId() == null ? null : lot.bordereau().get(l.ligneBordereauId());
        return lb != null && Objects.equals(lb.lotId(), lot.id()) ? lb : null;
    }

    private static void ecartPrix(List<Anomalie> a, Ligne l, String libelle, BigDecimal bordereau, BigDecimal saisi,
                                  BigDecimal tolerance) {
        if (depasse(z(saisi), z(bordereau), tolerance)) {
            a.add(ligne(Code.PRIX_DIFFERENT, libelle, l, z(bordereau), z(saisi)));
        }
    }

    static void garantieCumulee(Lot lot, Decompte d, List<Anomalie> a) {
        Integer n = d.numero();
        if (n == null || lot.decomptes().stream().anyMatch(o -> o.numero() != null && o.numero() > n)) {
            return;
        }
        BigDecimal rg = somme(lot.decomptes(), Decompte::garantie);
        BigDecimal attendu = z(lot.tauxGarantie()).multiply(somme(lot.decomptes(), Decompte::ttc));
        if (depasse(rg, attendu, TOLERANCE_RG)) {
            a.add(valeur(Code.RG_CUMULEE, "Retenue de garantie cumulée du lot différente du taux du lot", attendu, rg));
        }
    }

    static void detail(Decompte d, List<Anomalie> a) {
        if (d.retenueManuelle()) {
            a.add(simple(Code.RETENUE_MANUELLE, "Retenue saisie en montant au lieu d'être calculée par le taux"));
        }
        BigDecimal net = z(d.net());
        if (net.signum() < 0) {
            a.add(valeur(Code.NET_NEGATIF, "Net à payer négatif", null, net));
        }
        boolean chiffre = d.lignes().stream().anyMatch(l -> l.chiffre().ttc().signum() != 0)
                || d.extras().stream().anyMatch(e -> e.chiffre().ttc().signum() != 0);
        if (!chiffre && net.signum() != 0) {
            a.add(valeur(Code.NET_SANS_DETAIL, "Net à payer sans ligne ni travaux supplémentaires chiffrés", null, net));
        } else if (!chiffre) {
            a.add(simple(Code.DECOMPTE_VIDE, "Décompte sans ligne chiffrée ni travaux supplémentaires"));
        }
    }

    static void nonFacture(Lot lot, Decompte d, List<Anomalie> a) {
        Integer n = d.numero();
        if (d.facture() != null || z(d.net()).signum() <= 0 || n == null) {
            return;
        }
        if (lot.decomptes().stream().anyMatch(o -> o.numero() != null && o.numero() > n && o.facture() != null)) {
            a.add(valeur(Code.NON_FACTURE, "Décompte non facturé alors qu'un décompte suivant du lot l'est", null, d.net()));
        }
    }

    static void tva(Decompte d, List<Anomalie> a) {
        d.lignes().stream().filter(l -> inhabituelle(l.chiffre()))
                .forEach(l -> a.add(ligne(Code.TVA_INHABITUELLE, "Taux de TVA autre que 20 %", l, TVA_USUELLE, z(l.tva()))));
        d.extras().stream().filter(e -> inhabituelle(e.chiffre()))
                .forEach(e -> a.add(new Anomalie(Code.TVA_INHABITUELLE, "Taux de TVA autre que 20 % sur un travail supplémentaire",
                        e.id(), e.designation(), TVA_USUELLE, z(e.tva()), z(e.tva()).subtract(TVA_USUELLE), null)));
    }

    private static boolean inhabituelle(CalculDecompte.Ligne l) {
        return l.ttc().signum() != 0 && z(l.tva()).compareTo(TVA_USUELLE) != 0;
    }

    static void extrasRepetes(Lot lot, Decompte d, List<Anomalie> a) {
        List<Extra> deja = new ArrayList<>(avant(lot, d).flatMap(p -> p.extras().stream()).toList());
        for (Extra e : d.extras()) {
            if (deja.stream().anyMatch(x -> meme(x, e))) {
                a.add(new Anomalie(Code.EXTRA_REPETE, "Travail supplémentaire identique à un autre déjà saisi", e.id(),
                        e.designation(), null, null, null, null));
            }
            deja.add(e);
        }
    }

    private static boolean meme(Extra x, Extra e) {
        return e.designation() != null && !e.designation().isBlank() && x.designation() != null
                && x.designation().strip().equalsIgnoreCase(e.designation().strip())
                && z(x.quantite()).compareTo(z(e.quantite())) == 0
                && z(x.prixHT()).compareTo(z(e.prixHT())) == 0;
    }

    /** Décomptes du lot de numéro strictement inférieur (un numéro en double ne précède pas son jumeau). */
    private static Stream<Decompte> avant(Lot lot, Decompte d) {
        Integer n = d.numero();
        return n == null ? Stream.empty() : lot.decomptes().stream().filter(o -> o.numero() != null && o.numero() < n);
    }

    private static boolean depasse(BigDecimal enregistre, BigDecimal attendu, BigDecimal tolerance) {
        return enregistre.subtract(attendu).abs().compareTo(tolerance) > 0;
    }

    private static Anomalie ligne(Code code, String libelle, Ligne l, BigDecimal attendu, BigDecimal enregistre) {
        return new Anomalie(code, libelle, l.id(), l.designation(), attendu, enregistre, ecart(attendu, enregistre), null);
    }

    private static Anomalie valeur(Code code, String libelle, BigDecimal attendu, BigDecimal enregistre) {
        return new Anomalie(code, libelle, null, null, attendu, enregistre, ecart(attendu, enregistre), null);
    }

    private static Anomalie simple(Code code, String libelle) {
        return new Anomalie(code, libelle, null, null, null, null, null, null);
    }

    private static BigDecimal ecart(BigDecimal attendu, BigDecimal enregistre) {
        return attendu == null || enregistre == null ? null : enregistre.subtract(attendu);
    }

    private static BigDecimal somme(List<Decompte> l, Function<Decompte, BigDecimal> f) {
        return l.stream().map(f).map(ControleDecompte::z).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
