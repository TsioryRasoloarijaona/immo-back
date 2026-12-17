package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.services.projet.ImpressionDecompte.Ligne;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Rang;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Seul constructeur de l'arbre chapitres → lignes des impressions (FEATURE-imp3-impression-decomptes.md décision 1) :
 * profondeur quelconque, groupes sans ligne omis, ligne sans groupe (ou groupe inconnu) au premier niveau.
 */
final class ArbreDecompte {

    /** Chapitre {@code PrjMarketLineGrouping}, dans l'ordre d'affichage. */
    record Groupe(UUID id, UUID parent, String code, String description) {
    }

    private final Map<UUID, List<Groupe>> enfants = new HashMap<>();
    private final Map<UUID, List<Ligne>> lignes = new HashMap<>();
    private final Set<UUID> vus = new HashSet<>();

    private ArbreDecompte(Collection<Groupe> groupes, List<Ligne> lignesDuDecompte) {
        Map<UUID, Groupe> parId = new HashMap<>();
        groupes.forEach(g -> parId.put(g.id(), g));
        groupes.forEach(g -> enfants.computeIfAbsent(parId.containsKey(g.parent()) ? g.parent() : null,
                k -> new ArrayList<>()).add(g));
        lignesDuDecompte.forEach(l -> lignes.computeIfAbsent(parId.containsKey(l.groupe()) ? l.groupe() : null,
                k -> new ArrayList<>()).add(l));
    }

    static List<Rang> construire(Collection<Groupe> groupes, List<Ligne> lignes) {
        ArbreDecompte arbre = new ArbreDecompte(groupes, lignes);
        List<Rang> rangs = arbre.sous(null, 0);
        // Groupes pris dans un cycle de ParentId : jamais atteints depuis la racine, leurs lignes restent au premier niveau.
        arbre.lignes.forEach((groupe, ls) -> {
            if (groupe != null && !arbre.vus.contains(groupe)) {
                ls.forEach(l -> rangs.add(rang(0, l)));
            }
        });
        return rangs;
    }

    private List<Rang> sous(UUID parent, int niveau) {
        List<Rang> rangs = new ArrayList<>();
        for (Groupe g : enfants.getOrDefault(parent, List.of())) {
            if (vus.add(g.id())) {
                List<Rang> contenu = sous(g.id(), niveau + 1);
                if (!contenu.isEmpty()) {
                    rangs.add(new Rang(niveau, g.id(), g.code(), g.description(), null, total(contenu, niveau + 1)));
                    rangs.addAll(contenu);
                }
            }
        }
        lignes.getOrDefault(parent, List.of()).forEach(l -> rangs.add(rang(niveau, l)));
        return rangs;
    }

    /** Σ des Total HT des rangs d'un niveau (les rangs plus profonds sont déjà comptés dans leur groupe). */
    static BigDecimal total(List<Rang> rangs, int niveau) {
        return rangs.stream().filter(r -> r.niveau() == niveau).map(Rang::totalHT).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Rang rang(int niveau, Ligne l) {
        return new Rang(niveau, l.groupe(), l.code(), l.description(), l, l.totalHT());
    }
}
