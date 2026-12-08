package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.exceptions.ResourceNotFoundException;
import com.tsix.immocrm.services.droits.DroitsOmran;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** État OMRAN imprimable : code Arpent, libellé, droit {@code toolPrint}, rendu PDF de la fiche {@code T}. */
record EtatImpression<T>(String code, String libelle, String droit, Function<T, byte[]> rendu) {

    /** États dont le compte porte le droit, dans l'ordre du registre (vide sans droit, jamais 403). */
    static <T> List<ImpressionDisponibleDto> permis(List<EtatImpression<T>> etats, DroitsOmran droits) {
        if (etats.isEmpty()) {
            return List.of();
        }
        Set<String> permis = droits.parmi(etats.stream().map(EtatImpression::droit).distinct().toArray(String[]::new));
        return etats.stream().filter(e -> permis.contains(e.droit()))
                .map(e -> new ImpressionDisponibleDto(e.code(), e.libelle())).toList();
    }

    /** Rendu de l'état {@code code} : 404 s'il n'est pas au registre, puis 403 sans son droit. */
    static <T> byte[] imprimer(List<EtatImpression<T>> etats, String code, DroitsOmran droits, T fiche) {
        EtatImpression<T> etat = etats.stream().filter(e -> e.code().equals(code)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Impression « " + code + " » non proposée"));
        droits.exiger(etat.droit());
        return etat.rendu().apply(fiche);
    }
}
