package com.tsix.immocrm.dto.projet;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Aperçu d'un enregistrement ou d'une action de décompte : rien n'est écrit.")
public record SimulationDecompteDto(
        @Schema(description = "Fiche actuelle, lue sur la base source.") DecompteDetailDto avant,
        @Schema(description = "Fiche que donnerait l'enregistrement du même corps, ou l'action demandée.")
        DecompteDetailDto apres,
        @Schema(description = "Anomalies de l'état actuel, ERREUR d'abord.") List<AnomalieDto> anomaliesAvant,
        @Schema(description = "Anomalies de l'état d'après, ERREUR d'abord ; liste vide = rien à signaler.")
        List<AnomalieDto> anomalies) {
}
