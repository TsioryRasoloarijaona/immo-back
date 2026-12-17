package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.domain.achat.SoldeDocumentAchat;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.LigneDocumentAchatDto;
import com.tsix.immocrm.services.achat.document.CumulLivraison;
import com.tsix.immocrm.services.achat.document.CumulLivraison.LigneCumulee;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tsix.immocrm.services.achat.RequetesDocumentsAchat.uuid;

/** Cumuls de la FICHE d'un bon de livraison (FEATURE-imp4b-impression-livraisons.md « État 1 », décisions 1, 3, 4, 5). */
@Component
class CumulLivraisonService {

    // Antériorité par Code de BL en chaînes (« …-10 » < « …-9 »), comme OMRAN ; BL sans BC : aucun antérieur.
    private static final String ANTERIEUR = "d.BuyOrderId = bl.BuyOrderId AND d.DocType = 'DELIVRY' AND d.Code < bl.Code";

    private static final String ANTERIEURS = "SELECT d.PKey FROM BuyDocument bl JOIN BuyDocument d ON " + ANTERIEUR
            + " WHERE bl.PKey = :id";

    // SQL Server refuse un SUM sur une sous-requête (Msg 130) : réglé par pièce dans une table dérivée, puis sommé.
    private static final String TOTAUX = "SELECT bl.BuyOrderId, bc.Description AS BonCommande, t.HT, t.TVA, t.TTC, t.Net, "
            + "r.Regle FROM BuyDocument bl LEFT JOIN BuyDocument bc ON bc.PKey = bl.BuyOrderId "
            + "CROSS APPLY (SELECT SUM(d.AmountHT) HT, SUM(d.AmountVat) TVA, SUM(d.AmountTTC) TTC, SUM(d.AmountToPay) Net "
            + "FROM BuyDocument d WHERE d.PKey = bl.PKey OR (" + ANTERIEUR + ")) t "
            + "CROSS APPLY (SELECT SUM(x.Regle) Regle FROM (SELECT (" + SoldeDocumentAchat.SQL_REGLE + ") Regle "
            + "FROM BuyDocument d WHERE d.DocType IN ('INVOICE', 'DOCUMENT_TO_PAY') "
            + "AND (d.PKey = bl.BuyInvoiceId OR d.BuyOrderId = bl.BuyOrderId)) x) r WHERE bl.PKey = :id";

    private record Totaux(UUID bonCommandeId, String bonCommande, BigDecimal ht, BigDecimal tva, BigDecimal ttc,
                          BigDecimal net, BigDecimal regle) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final RequetesDocumentsAchat requetes;

    CumulLivraisonService(NamedParameterJdbcTemplate jdbc, RequetesDocumentsAchat requetes) {
        this.jdbc = jdbc;
        this.requetes = requetes;
    }

    CumulLivraison cumul(DocumentAchatDetailDto fiche) {
        UUID id = fiche.document().id();
        Map<String, String> parametre = Map.of("id", id.toString());
        Totaux t = jdbc.queryForObject(TOTAUX, parametre, (rs, n) -> new Totaux(uuid(rs, "BuyOrderId"),
                rs.getString("BonCommande"), rs.getBigDecimal("HT"), rs.getBigDecimal("TVA"), rs.getBigDecimal("TTC"),
                rs.getBigDecimal("Net"), rs.getBigDecimal("Regle")));
        Objects.requireNonNull(t);
        List<UUID> anterieurs = jdbc.query(ANTERIEURS, parametre, (rs, n) -> uuid(rs, "PKey"));
        List<UUID> ids = new ArrayList<>(anterieurs);
        ids.add(id);
        if (t.bonCommandeId() != null) {
            ids.add(t.bonCommandeId());
        }
        Map<UUID, List<LigneDocumentAchatDto>> lignes = requetes.lignes(ids);
        List<LigneDocumentAchatDto> duBl = lignes.getOrDefault(id, List.of());
        List<LigneDocumentAchatDto> precedentes = anterieurs.stream()
                .flatMap(a -> lignes.getOrDefault(a, List.of()).stream()).toList();
        Map<String, List<LigneDocumentAchatDto>> commandees = parCode(lignes.getOrDefault(t.bonCommandeId(), List.of()));
        Map<String, List<LigneDocumentAchatDto>> anterieures = parCode(precedentes);
        List<LigneCumulee> cumulees = duBl.stream().map(l -> {
            List<LigneDocumentAchatDto> avant = anterieures.getOrDefault(l.code(), List.of());
            BigDecimal anterieur = somme(avant, LigneDocumentAchatDto::quantite);
            return new LigneCumulee(l, somme(commandees.getOrDefault(l.code(), List.of()), LigneDocumentAchatDto::quantite),
                    anterieur, anterieur.add(zero(l.quantite())),
                    somme(avant, LigneDocumentAchatDto::totalHT).add(zero(l.totalHT())),
                    somme(avant, LigneDocumentAchatDto::totalTTC).add(zero(l.totalTTC())));
        }).toList();
        return new CumulLivraison(t.bonCommande(), cumulees,
                FicheAchatService.recapTva(Stream.concat(duBl.stream(), precedentes.stream()).toList()),
                t.ht(), t.tva(), t.ttc(), SoldeDocumentAchat.de(t.net(), t.regle()));
    }

    /** Lignes regroupées par Code ; une ligne sans code ne se rapproche d'aucune autre. */
    private static Map<String, List<LigneDocumentAchatDto>> parCode(List<LigneDocumentAchatDto> lignes) {
        return lignes.stream().filter(l -> l.code() != null).collect(Collectors.groupingBy(LigneDocumentAchatDto::code));
    }

    private static BigDecimal somme(List<LigneDocumentAchatDto> lignes, Function<LigneDocumentAchatDto, BigDecimal> valeur) {
        return DocumentsAchatService.somme(lignes.stream().map(valeur));
    }

    private static BigDecimal zero(BigDecimal valeur) {
        return valeur == null ? BigDecimal.ZERO : valeur;
    }
}
