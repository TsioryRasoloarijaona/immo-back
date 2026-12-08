package com.tsix.immocrm.dto.achat;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Impression proposée pour une pièce d'achat (état OMRAN AdmReportData), droit d'impression vérifié.")
public record ImpressionDisponibleDto(
        @Schema(description = "Code stable de l'impression, à passer à …/impressions/{code}.pdf.", example = "fiche")
        String code,
        @Schema(description = "Libellé OMRAN de l'état.", example = "FICHE") String libelle) {
}
