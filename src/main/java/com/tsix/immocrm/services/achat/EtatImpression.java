package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.exceptions.ForbiddenException;
import com.tsix.immocrm.exceptions.ResourceNotFoundException;
import com.tsix.immocrm.services.droits.DroitsOmran;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * État OMRAN imprimable : code Arpent, libellé, droits {@code toolPrint} de la fiche {@code T} (un seul suffit),
 * rendu PDF de la fiche.
 */
record EtatImpression<T>(String code, String libelle, Function<T, List<String>> droits, Function<T, byte[]> rendu) {

    EtatImpression(String code, String libelle, String droit, Function<T, byte[]> rendu) {
        this(code, libelle, fiche -> List.of(droit), rendu);
    }

    /** États à droit fixe, sans fiche. */
    static <T> List<ImpressionDisponibleDto> permis(List<EtatImpression<T>> etats, DroitsOmran droits) {
        return permis(etats, droits, null);
    }

    /** États dont le compte porte l'un des droits, dans l'ordre du registre (vide sans droit, jamais 403). */
    static <T> List<ImpressionDisponibleDto> permis(List<EtatImpression<T>> etats, DroitsOmran droits, T fiche) {
        if (etats.isEmpty()) {
            return List.of();
        }
        Set<String> portes = droits.parmi(etats.stream().flatMap(e -> e.droits().apply(fiche).stream()).distinct()
                .toArray(String[]::new));
        return etats.stream().filter(e -> e.droits().apply(fiche).stream().anyMatch(portes::contains))
                .map(e -> new ImpressionDisponibleDto(e.code(), e.libelle())).toList();
    }

    /** Rendu de l'état {@code code} : 404 s'il n'est pas au registre, puis 403 sans aucun de ses droits. */
    static <T> byte[] imprimer(List<EtatImpression<T>> etats, String code, DroitsOmran droits, T fiche) {
        EtatImpression<T> etat = etats.stream().filter(e -> e.code().equals(code)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Impression « " + code + " » non proposée"));
        if (permis(List.of(etat), droits, fiche).isEmpty()) {
            throw new ForbiddenException("Vous n'avez pas le droit d'effectuer cette action.");
        }
        return etat.rendu().apply(fiche);
    }
}
