package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.achat.MontantsPieceAchat;
import com.tsix.immocrm.domain.achat.MontantsPieceAchat.Totaux;
import com.tsix.immocrm.domain.achat.MoyennePonderee;
import com.tsix.immocrm.dto.achat.demandes.DemandeAchatFiche;
import com.tsix.immocrm.dto.achat.demandes.LigneOffreDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.OffreDemandeAchat;
import com.tsix.immocrm.entities.buy.BuySelectionLine;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.pdf.PdfPTable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tsix.immocrm.services.achat.document.DiaPdfRenderer.ESTIMATION;
import static com.tsix.immocrm.services.achat.document.DiaPdfRenderer.el;
import static com.tsix.immocrm.services.achat.document.DiaPdfRenderer.v;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.champs;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.tableau;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.taux;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Corps des 3 comparaisons d'offres d'une DIA (FEATURE-imp5b / imp5c-impression-dia.md). */
final class ComparaisonsDia {

    private static final String COMPARAISON = "COMPARAISON";
    private static final String TOTAL_HT = "Total HT";
    private static final String PIED =
            "Moyenne pondéré = ((moins disant + 4 fois moyenne arithmétique + le plus disant) / 6)";
    private static final Totaux SANS_MONTANT = new Totaux(null, null, null);
    private static final Comparator<Colonne> PAR_HT = Comparator
            .comparing((Colonne c) -> c.montants().ht(), Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Colonne::code, Comparator.nullsFirst(Comparator.naturalOrder()));

    private enum Mode { SIMPLE, PONDEREE, DIFFERENCES }

    /** Une offre (ou l'ESTIMATION) : montants du tableau 1, PU HT net de chaque ligne de la DIA. */
    private record Colonne(String libelle, String code, Totaux montants, Function<BuySelectionLine, BigDecimal> prix) {
    }

    private ComparaisonsDia() {
    }

    /** COMPARAISON (5b) : offres triées par HT puis ESTIMATION en dernier. */
    static Consumer<Document> comparaison(ImpressionDia d) {
        List<Colonne> colonnes = new ArrayList<>(d.offres().stream().map(o -> offre(o, totaux(o))).sorted(PAR_HT).toList());
        colonnes.add(estimation(d, null));
        return corps(COMPARAISON, d, colonnes, d.lignes(), Mode.SIMPLE);
    }

    /** COMPARAISON PONDERE : ESTIMATION triée parmi les offres sur ConfidentialPriceHT, moyenne pondérée ESTIMATION comprise. */
    static Consumer<Document> ponderee(ImpressionDia d) {
        List<Colonne> colonnes = Stream.concat(d.offres().stream().map(o -> offre(o, totaux(o))), Stream.of(estimation(d, ESTIMATION)))
                .sorted(PAR_HT).toList();
        return corps(COMPARAISON, d, colonnes, d.lignes(), Mode.PONDEREE);
    }

    /** COMPARAISON DES DIFFERENCES : lignes dont le Total HT diffère d'un devis à l'autre, montants = Σ de ces lignes. */
    static Consumer<Document> differences(ImpressionDia d) {
        Set<String> divergents = codesDivergents(d.offres());
        List<Colonne> colonnes = d.offres().stream()
                .map(o -> offre(o, totauxDivergents(o, divergents))).sorted(PAR_HT).toList();
        List<BuySelectionLine> lignes = d.lignes().stream().filter(l -> divergents.contains(l.getCode())).toList();
        return corps("COMPARAISON DES DIFFERENCES", d, colonnes, lignes, Mode.DIFFERENCES);
    }

    private static Consumer<Document> corps(String titre, ImpressionDia d, List<Colonne> colonnes,
                                            List<BuySelectionLine> lignes, Mode mode) {
        DemandeAchatFiche f = d.fiche();
        return doc -> {
            titre(doc, titre);
            ajouter(doc, champs("Entité", el(f.societe()), "Projet", el(f.projet()),
                    "Demande interne d'achat", texte(f.code()) + " " + texte(f.description())));
            // COMPARAISON simple : « — » pour une valeur absente ; DIFFERENCES : blanc (offre sans ligne divergente).
            Function<Object, String> cellule = mode == Mode.SIMPLE ? DiaPdfRenderer::v : MiseEnPagePdf::texte;
            ajouter(doc, tableau(List.of("Fournisseur", "Offre", "Montant HT", "TVA", "Montant TTC"), colonnes.stream()
                    .map(c -> List.of(c.libelle(), cellule.apply(c.code()), cellule.apply(c.montants().ht()),
                            texte(c.montants().tva()), cellule.apply(c.montants().ttc()))).toList(), 2));
            if (!lignes.isEmpty()) {
                section(doc, "Bordereau");
                ajouter(doc, croise(colonnes, lignes, mode));
            }
            if (mode != Mode.SIMPLE) {
                ajouter(doc, paragraphe(PIED, NORMAL));
            }
        };
    }

    private static Colonne offre(OffreDemandeAchat o, Totaux montants) {
        Map<String, BigDecimal> prix = o.lignes().stream()
                .filter(l -> l.code() != null && l.prixApresRemiseHT() != null)
                .collect(Collectors.toMap(LigneOffreDemandeAchat::code, LigneOffreDemandeAchat::prixApresRemiseHT,
                        (a, b) -> a));
        return new Colonne(el(o.fournisseur()), o.code(), montants, l -> prix.get(l.getCode()));
    }

    private static Colonne estimation(ImpressionDia d, String code) {
        return new Colonne(ESTIMATION, code, d.estimation(), l -> ImpressionDia.montants(l).prixUnitaireHTNet());
    }

    private static Totaux totaux(OffreDemandeAchat o) {
        return new Totaux(o.totalHT(), o.totalTVA(), o.totalTTC());
    }

    /** Codes de ligne dont le Total HT n'est pas le même chez tous les devis qui l'offrent (un seul devis : identique). */
    private static Set<String> codesDivergents(List<OffreDemandeAchat> offres) {
        Map<String, Set<BigDecimal>> totaux = new HashMap<>();
        offres.forEach(o -> o.lignes().stream().filter(l -> l.code() != null && l.totalHT() != null)
                .forEach(l -> totaux.computeIfAbsent(l.code(), k -> new TreeSet<>()).add(l.totalHT())));
        return totaux.entrySet().stream().filter(e -> e.getValue().size() > 1).map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    // Les lignes d'offre du DTO n'ont pas de FODEC : TVA et TTC des lignes divergentes sans FODEC.
    private static Totaux totauxDivergents(OffreDemandeAchat o, Set<String> divergents) {
        List<MontantsPieceAchat.Ligne> lignes = o.lignes().stream().filter(l -> divergents.contains(l.code()))
                .map(l -> new MontantsPieceAchat.Ligne(l.quantite(), l.prixUnitaireHT(), l.remise(), null, l.tauxTVA()))
                .toList();
        return lignes.isEmpty() ? SANS_MONTANT : MontantsPieceAchat.totaux(lignes);
    }

    /** Lignes du bordereau × colonnes : PU HT net, Total HT = PU × quantité de la DIA ; moyenne et écart selon le mode. */
    private static PdfPTable croise(List<Colonne> colonnes, List<BuySelectionLine> lignes, Mode mode) {
        List<String> entetes = new ArrayList<>(List.of("Code", "Description", "Unité", "Quantité"));
        if (mode != Mode.SIMPLE) {
            entetes.add("Moyenne pondérée");
        }
        colonnes.forEach(c -> {
            entetes.addAll(List.of(c.libelle() + " PU HT", TOTAL_HT));
            if (mode == Mode.DIFFERENCES) {
                entetes.add("Ecart");
            }
        });
        return tableau(entetes, lignes.stream().map(l -> rangee(l, colonnes, mode)).toList(), 3);
    }

    private static List<String> rangee(BuySelectionLine l, List<Colonne> colonnes, Mode mode) {
        List<BigDecimal> prix = colonnes.stream().map(c -> c.prix().apply(l)).toList();
        BigDecimal moyenne = MoyennePonderee.de(prix);
        List<String> r = new ArrayList<>(List.of(v(l.getCode()), v(l.getDescription()), v(l.getUnity()),
                v(l.getQuantity())));
        if (mode != Mode.SIMPLE) {
            r.add(v(moyenne));
        }
        prix.forEach(pu -> {
            r.addAll(prixEtTotal(pu, l.getQuantity()));
            if (mode == Mode.DIFFERENCES) {
                r.add(taux(MoyennePonderee.ecart(pu, moyenne)));
            }
        });
        return r;
    }

    // voir FEATURE-imp5b-impression-dia.md « COMPARAISON » : le modèle OMRAN multiplie par la quantité de la DIA.
    private static List<String> prixEtTotal(BigDecimal pu, BigDecimal quantite) {
        BigDecimal total = pu == null || quantite == null ? null : pu.multiply(quantite);
        return List.of(v(pu), v(total));
    }
}
