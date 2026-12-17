package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.achat.MontantsPieceAchat;
import com.tsix.immocrm.domain.achat.MontantsPieceAchat.Totaux;
import com.tsix.immocrm.dto.achat.demandes.DemandeAchatFiche;
import com.tsix.immocrm.dto.achat.demandes.ElementDemandeAchat;
import com.tsix.immocrm.entities.buy.BuySelectionGroup;
import com.tsix.immocrm.entities.buy.BuySelectionLine;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.PageSize;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.champs;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.tableau;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.taux;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/**
 * BORDEREAU DES PRIX et sa version VIERGE (modèles OMRAN {@code BuySelectionPriceSchedule*}, FEATURE-imp5c-impression-dia.md) :
 * arbre des groupes, total d'un groupe = Σ des feuilles de son sous-arbre ; vierge = aucun montant.
 */
final class BordereauDiaPdf {

    private static final UUID RACINE = new UUID(0, 0);
    private static final String CODE = "CODE";
    private static final String DESCRIPTION = "DESCRIPTION";
    private static final String UNITE = "UNITE";
    private static final String PU_HT = "PU HT";
    private static final String TVA = "TVA";

    private BordereauDiaPdf() {
    }

    static byte[] rendre(ImpressionDia d, String titre, boolean vierge, String pied) {
        DemandeAchatFiche f = d.fiche();
        Arbre arbre = new Arbre(d.groupes(), d.lignes(), vierge);
        Totaux e = d.estimation();
        return MiseEnPagePdf.rendre(PageSize.A4, pied, doc -> {
            titre(doc, titre);
            ajouter(doc, champs("ENTITE JURIDIQUE :", libelle(f.societe()), "PROJET :", libelle(f.projet()),
                    "CODE DEMANDE INTERNE D'ACHAT :", texte(f.code()), "DEMANDE INTERNE D'ACHAT :", texte(f.description())));
            List<List<String>> lignes = new ArrayList<>();
            arbre.ecrire(RACINE, lignes);
            ajouter(doc, tableau(List.of(CODE, DESCRIPTION, UNITE, "QUANTITE", PU_HT, TVA, "Total HT"), lignes));
            ajouter(doc, champs("Total HT", montant(e.ht(), vierge), "Total TVA", montant(tva(e), vierge),
                    "Total TTC", montant(e.ttc(), vierge)));
            if (!d.approvisionnements().isEmpty()) {
                section(doc, "APPROVISIONNEMENTS");
                ajouter(doc, tableau(List.of("O.D.T.", CODE, DESCRIPTION, UNITE, TVA, PU_HT), d.approvisionnements().stream()
                        .map(a -> List.of(texte(a.ordre()), texte(a.code()), texte(a.description()), texte(a.unite()),
                                taux(a.tva()), montant(a.prixUnitaireHT(), vierge))).toList()));
            }
        });
    }

    // Repli sur l'estimation (PriceEstimatedHT/TTC) : la TVA n'y est pas stockée, elle vaut TTC − HT comme dans OMRAN.
    private static BigDecimal tva(Totaux e) {
        return e.ht() == null || e.ttc() == null ? null : e.ttc().subtract(e.ht());
    }

    private static String montant(Object valeur, boolean vierge) {
        return vierge ? "" : texte(valeur);
    }

    private static String libelle(ElementDemandeAchat e) {
        if (e == null) {
            return "";
        }
        return texte(e.libelle() == null ? e.code() : e.libelle());
    }

    /** Un nœud de l'arbre : un groupe ou une ligne-feuille. */
    private record Noeud(Integer ordre, BuySelectionGroup groupe, BuySelectionLine ligne) {
    }

    private static final Comparator<Noeud> ORDRE = Comparator
            .comparing(Noeud::ordre, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(n -> n.groupe() == null);

    /** Enfants par parent ; un parent inconnu (groupe absent ou d'une autre DIA) rattache le nœud à la racine. */
    private static final class Arbre {
        private final Map<UUID, List<Noeud>> enfants = new HashMap<>();
        private final boolean vierge;

        Arbre(List<BuySelectionGroup> groupes, List<BuySelectionLine> lignes, boolean vierge) {
            this.vierge = vierge;
            Set<UUID> connus = groupes.stream().map(BuySelectionGroup::getId).collect(Collectors.toSet());
            groupes.forEach(g -> rattacher(parent(g.getParentId(), connus, g.getId()), new Noeud(g.getSorting(), g, null)));
            lignes.forEach(l -> rattacher(parent(l.getBuySelectionGroupId(), connus, null), new Noeud(l.getSorting(), null, l)));
            enfants.values().forEach(l -> l.sort(ORDRE));
        }

        private static UUID parent(UUID parent, Set<UUID> connus, UUID soi) {
            return parent != null && connus.contains(parent) && !parent.equals(soi) ? parent : RACINE;
        }

        private void rattacher(UUID parent, Noeud n) {
            enfants.computeIfAbsent(parent, k -> new ArrayList<>()).add(n);
        }

        void ecrire(UUID parent, List<List<String>> lignes) {
            for (Noeud n : enfants.getOrDefault(parent, List.of())) {
                if (n.groupe() == null) {
                    BuySelectionLine l = n.ligne();
                    MontantsPieceAchat.Ligne m = ImpressionDia.montants(l);
                    lignes.add(List.of(texte(l.getCode()), texte(l.getDescription()), texte(l.getUnity()),
                            texte(l.getQuantity()), montant(m.prixUnitaireHTNet(), vierge), taux(l.getVatRatio()),
                            montant(m.totalHT(), vierge)));
                } else {
                    BuySelectionGroup g = n.groupe();
                    lignes.add(List.of(texte(g.getCode()), texte(g.getDescription()), "", "", "", "",
                            montant(total(g.getId()), vierge)));
                    ecrire(g.getId(), lignes);
                }
            }
        }

        private BigDecimal total(UUID groupe) {
            return enfants.getOrDefault(groupe, List.of()).stream()
                    .map(n -> n.groupe() == null ? ImpressionDia.montants(n.ligne()).totalHT() : total(n.groupe().getId()))
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }
}
