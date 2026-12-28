package com.tsix.immocrm.dto.projet;

import com.tsix.immocrm.domain.projet.ControleDecompte;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

@Schema(description = "Anomalie relevée sur un décompte ; les champs sans objet pour ce code sont null.")
public record AnomalieDto(
        @Schema(description = "Code du contrôle en défaut.") ControleDecompte.Code code,
        @Schema(description = "ERREUR = chiffre différent du recalcul ou des autres décomptes ; A_VERIFIER = signalement à examiner.") ControleDecompte.Gravite gravite,
        @Schema(description = "Explication en français, lisible sans connaître le schéma.") String libelle,
        @Schema(description = "Ligne ou travail supplémentaire concerné (PKey), null si l'anomalie porte sur le décompte.")
        UUID ligneId,
        @Schema(description = "Désignation de la ligne concernée, null si l'anomalie porte sur le décompte.") String ligneDesignation,
        @Schema(description = "Valeur attendue (recalcul, cumul, bordereau…), null sans objet.") BigDecimal attendu,
        @Schema(description = "Valeur enregistrée, null sans objet.") BigDecimal enregistre,
        @Schema(description = "enregistre − attendu, null si l'un des deux manque.") BigDecimal ecart,
        @Schema(description = "DEPASSEMENT_MARCHE seulement : min(quantité de la période, excédent) × PU HT ; null sinon.")
        BigDecimal impactHT) {

    public static AnomalieDto de(ControleDecompte.Anomalie a) {
        return new AnomalieDto(a.code(), a.code().gravite(), a.libelle(), a.ligneId(), a.ligneDesignation(), a.attendu(),
                a.enregistre(), a.ecart(), a.impactHT());
    }
}
