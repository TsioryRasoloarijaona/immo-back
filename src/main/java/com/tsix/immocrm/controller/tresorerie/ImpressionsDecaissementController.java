package com.tsix.immocrm.controller.tresorerie;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.ImpressionsDecaissementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Trésorerie")
@RestController
@RequestMapping("/api/tresorerie/decaissements/{id}/impressions")
public class ImpressionsDecaissementController {

    private static final String ID_REGLEMENT = "Id du décaissement (StlSettlement.PKey).";

    private final ImpressionsDecaissementService impressions;

    public ImpressionsDecaissementController(ImpressionsDecaissementService impressions) {
        this.impressions = impressions;
    }

    @GetMapping
    @Operation(summary = "Impressions proposées pour un décaissement, selon le droit d'impression du compte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "États imprimables, dans l'ordre OMRAN ; vide sans droit."),
            @ApiResponse(responseCode = "403", description = "Droit d'écran des décaissements absent (même règle que la fiche).",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Décaissement introuvable ou hors périmètre (même règle que la fiche).",
                    content = @Content)
    })
    public List<ImpressionDisponibleDto> lister(@Parameter(description = ID_REGLEMENT) @PathVariable UUID id) {
        return impressions.lister(id);
    }

    @GetMapping("/{code}.pdf")
    @Operation(summary = "Impression d'un décaissement par code d'état (PDF inline)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "PDF.", content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "403", description = "Droit d'écran des décaissements ou droit d'impression absent.",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Décaissement introuvable ou hors périmètre, ou code inconnu.",
                    content = @Content)
    })
    public ResponseEntity<byte[]> imprimer(@Parameter(description = ID_REGLEMENT) @PathVariable UUID id,
                                           @Parameter(description = "Code de l'impression (voir la liste).", example = "fiche")
                                           @PathVariable String code) {
        return impressions.imprimer(id, code).reponse(code);
    }
}
