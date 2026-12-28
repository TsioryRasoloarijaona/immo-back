package com.tsix.immocrm.dto.projet;

import com.tsix.immocrm.dto.common.PageDto;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Contrôles des décomptes de la liste : décomptes examinés, comptage par code et page des décomptes en anomalie.")
public record ControlesDecomptesDto(
        @Schema(description = "Nombre de décomptes examinés : ceux des filtres de liste, avant gravite / codes.") int controles,
        @Schema(description = "Code → nombre de décomptes portant ce code, après gravite / codes ; codes à 0 absents.")
        Map<String, Integer> parCode,
        @Schema(description = "Décomptes gardant au moins une anomalie après gravite / codes, date puis code décroissants.")
        PageDto<ControleDecompteDto> page) {
}
