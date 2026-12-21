package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.MontantsLot;
import com.tsix.immocrm.dto.projet.BordereauDto.TotauxBordereauDto;
import com.tsix.immocrm.dto.projet.GroupeBordereauDto;
import com.tsix.immocrm.dto.projet.LigneBordereauDto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Bordereau imprimé (FEATURE-imp6-impression-lots.md IMP-6c) : lignes et chapitres du DTO en arbre, mêlés par ordre puis
 * code à chaque niveau ; Total HT d'un chapitre = Σ des qté × PU bruts de ses lignes descendantes, arrondie une fois.
 */
public record BordereauImprime(List<Rang> rangs, TotauxBordereauDto totaux) {

    /** Ligne ou chapitre ({@code chapitre}) ; un chapitre n'a que code, désignation et Total HT. */
    public record Rang(int niveau, boolean chapitre, String code, String designation, String unite, BigDecimal quantite,
                       BigDecimal prixUnitaireHT, BigDecimal totalHT, BigDecimal tauxTVA) {
    }

    private record Noeud(Integer ordre, String code, GroupeBordereauDto groupe, LigneBordereauDto ligne) {
    }

    private static final Comparator<Noeud> ORDRE = Comparator
            .comparing(Noeud::ordre, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Noeud::code, Comparator.nullsFirst(Comparator.naturalOrder()));

    static BordereauImprime de(List<GroupeBordereauDto> groupes, List<LigneBordereauDto> lignes, TotauxBordereauDto totaux) {
        Set<UUID> connus = groupes.stream().map(GroupeBordereauDto::id).collect(Collectors.toSet());
        // Clé null = racine ; un parent inconnu (groupe de stock exclu) ramène à la racine.
        Map<UUID, List<Noeud>> enfants = new HashMap<>();
        groupes.forEach(g -> enfants.computeIfAbsent(connus.contains(g.parentId()) ? g.parentId() : null,
                k -> new ArrayList<>()).add(new Noeud(g.ordre(), g.code(), g, null)));
        lignes.forEach(l -> enfants.computeIfAbsent(connus.contains(l.groupeId()) ? l.groupeId() : null,
                k -> new ArrayList<>()).add(new Noeud(l.ordre(), l.code(), null, l)));
        List<Rang> rangs = new ArrayList<>();
        ajouter(null, 0, enfants, rangs);
        return new BordereauImprime(rangs, totaux);
    }

    /** Ajoute les enfants de {@code parent} (récursivement) et rend la somme non arrondie de leurs lignes. */
    private static BigDecimal ajouter(UUID parent, int niveau, Map<UUID, List<Noeud>> enfants, List<Rang> rangs) {
        BigDecimal somme = BigDecimal.ZERO;
        for (Noeud n : enfants.getOrDefault(parent, List.of()).stream().sorted(ORDRE).toList()) {
            LigneBordereauDto l = n.ligne();
            if (l != null) {
                rangs.add(new Rang(niveau, false, l.code(), l.designation(), l.unite(), l.quantite(), l.prixUnitaireHT(),
                        l.totalHT(), l.tauxTVA()));
                if (l.quantite() != null && l.prixUnitaireHT() != null) {
                    somme = somme.add(l.quantite().multiply(l.prixUnitaireHT()));
                }
            } else {
                GroupeBordereauDto g = n.groupe();
                int position = rangs.size();
                rangs.add(null);
                BigDecimal total = ajouter(g.id(), niveau + 1, enfants, rangs);
                rangs.set(position, new Rang(niveau, true, g.code(), g.description(), null, null, null,
                        MontantsLot.arrondi(total), null));
                somme = somme.add(total);
            }
        }
        return somme;
    }
}
