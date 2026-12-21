package com.tsix.immocrm.domain.projet;

import com.tsix.immocrm.domain.projet.VerificationDatesLot.DateNommee;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** R1 de FEATURE-ld3-petits-ecarts.md : la date nommée est la première date précédente (ordre de la chaîne) plus tardive. */
class VerificationDatesLotTest {

    private static DateNommee date(String libelle, int jour, int mois) {
        return new DateNommee(libelle, LocalDate.of(2025, mois, jour));
    }

    @Test
    void r1_seuleDatePrecedentePlusTardive_estNommee() {
        List<DateNommee> chaine = List.of(date("D1", 10, 1), date("D2", 20, 1), date("D3", 15, 1));

        assertThat(VerificationDatesLot.premiereErreur(chaine))
                .contains("La date 'D3' doit être supérieure ou égale à la date 'D2'.");
    }

    @Test
    void r1_premiereDatePlusTardiveDansLOrdreDeLaChaine_estNommee_pasLaPlusTardive() {
        List<DateNommee> chaine = List.of(date("D1", 20, 1), date("D2", 25, 1), date("D3", 5, 1));

        assertThat(VerificationDatesLot.premiereErreur(chaine))
                .contains("La date 'D3' doit être supérieure ou égale à la date 'D1'.");
    }

    @Test
    void r1_dateNulleIgnoree_egaliteAcceptee_aucuneErreur() {
        List<DateNommee> chaine = List.of(new DateNommee("D1", null), date("D2", 10, 1), date("D3", 10, 1));

        assertThat(VerificationDatesLot.premiereErreur(chaine)).isEmpty();
    }
}
