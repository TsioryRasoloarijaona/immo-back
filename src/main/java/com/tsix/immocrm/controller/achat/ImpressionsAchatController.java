package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.ImpressionsAchatService;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Achat")
@RestController
@RequestMapping("/api/achat/documents/{id}/impressions")
public class ImpressionsAchatController {

    private static final String ID_PIECE = "Id de la pièce (BuyDocument.PKey).";

    private final ImpressionsAchatService impressions;

    public ImpressionsAchatController(ImpressionsAchatService impressions) {
        this.impressions = impressions;
    }

    @GetMapping
    @Operation(summary = "Impressions proposées pour une pièce d'achat, selon sa nature et les droits du compte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "États imprimables, dans l'ordre OMRAN ; vide sans droit ou sans état."),
            @ApiResponse(responseCode = "404", description = "Pièce introuvable ou hors périmètre (même règle que la fiche).",
                    content = @Content)
    })
    public List<ImpressionDisponibleDto> lister(@Parameter(description = ID_PIECE) @PathVariable UUID id) {
        return impressions.lister(id);
    }

    @GetMapping("/{code}.pdf")
    @Operation(summary = "Impression d'une pièce d'achat par code d'état (PDF inline)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "PDF.", content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "403", description = "Droit d'impression de la liste de la nature absent.",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Pièce introuvable ou hors périmètre, ou code non proposé "
                    + "pour sa nature.", content = @Content)
    })
    public ResponseEntity<byte[]> imprimer(@Parameter(description = ID_PIECE) @PathVariable UUID id,
                                           @Parameter(description = "Code de l'impression (voir la liste).", example = "fiche")
                                           @PathVariable String code) {
        Impression impression = impressions.imprimer(id, code);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(code + "-" + impression.code().replace('/', '-') + ".pdf").build().toString())
                .body(impression.pdf());
    }
}
