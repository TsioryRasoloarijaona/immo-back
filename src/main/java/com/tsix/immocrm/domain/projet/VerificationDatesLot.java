package com.tsix.immocrm.domain.projet;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** R8 de FEATURE-lot-fiche-parite.md : chaque date renseignée ≥ toutes les dates renseignées qui la précèdent. */
public final class VerificationDatesLot {

    private VerificationDatesLot() {
    }

    public record DateNommee(String libelle, LocalDate date) {
    }

    /** Message du premier couple fautif (dans l'ordre de la chaîne), vide si la chaîne est croissante. */
    public static Optional<String> premiereErreur(List<DateNommee> chaine) {
        List<DateNommee> renseignees = chaine.stream().filter(d -> d.date() != null).toList();
        for (int i = 0; i < renseignees.size(); i++) {
            DateNommee d = renseignees.get(i);
            Optional<DateNommee> plusTardive = renseignees.subList(0, i).stream()
                    .filter(p -> p.date().isAfter(d.date())).findFirst();
            if (plusTardive.isPresent()) {
                return Optional.of("La date '%s' doit être supérieure ou égale à la date '%s'."
                        .formatted(d.libelle(), plusTardive.get().libelle()));
            }
        }
        return Optional.empty();
    }
}
