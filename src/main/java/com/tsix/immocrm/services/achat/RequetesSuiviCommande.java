package com.tsix.immocrm.services.achat;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.services.achat.RequetesDocumentsAchat.jour;

/**
 * Quantités du « SUIVI DU BON DE COMMANDE » (modèle OMRAN {@code BuyOrderAndDeliveryLines}) : lignes BC et BL rapprochées
 * par {@code Code} de ligne comme OMRAN, sans ses jointures internes sur la société et le projet (FEATURE-imp4a, décision 3).
 */
@Component
public class RequetesSuiviCommande {

    /** Ligne de BC et son cumul livré par les BL du BC. */
    public record Cumul(String code, String description, BigDecimal commande, BigDecimal livre, BigDecimal reste) {
    }

    /** Ligne du suivi : sans BL (numéro, date et livré vides) ou une ligne d'un BL, reste cumulé jusqu'à ce BL. */
    public record Livraison(String code, String description, BigDecimal commande, String numero, LocalDate date,
                            BigDecimal livre, BigDecimal reste) {
    }

    private static final String LIVRE = "SELECT ISNULL(SUM(dl.Quantity), 0) FROM BuyDocumentLine dl "
            + "JOIN BuyDocument d ON d.PKey = dl.BuyDocumentId WHERE d.BuyOrderId = :id AND d.DocType = 'DELIVRY' "
            + "AND dl.Code = l.Code";

    private static final String CUMUL = "SELECT l.Code, l.Description, l.Quantity AS Commande, x.Livre, "
            + "l.Quantity - x.Livre AS Reste FROM BuyDocumentLine l CROSS APPLY (" + LIVRE + ") x(Livre) "
            + "WHERE l.BuyDocumentId = :id ORDER BY l.Sorting ASC";

    // Reste cumulé : BL de code ≤ celui du BL courant (comparaison de chaînes, comme OMRAN).
    private static final String SUIVI = "SELECT l.Code, l.Description, '' AS BaseBl, NULL AS NumeroBl, NULL AS DateBl, "
            + "l.Quantity AS Commande, NULL AS Livre, l.Quantity AS Reste FROM BuyDocumentLine l WHERE l.BuyDocumentId = :id "
            + "UNION ALL SELECT DISTINCT l.Code, l.Description, b.Code, IIF(ISNULL(b.DocRef, '') = '', b.Code, b.DocRef), "
            + "b.DocDate, l.Quantity, bl.Quantity, l.Quantity - (" + LIVRE + " AND d.Code <= b.Code) "
            + "FROM BuyDocumentLine l JOIN BuyDocument b ON b.BuyOrderId = l.BuyDocumentId AND b.DocType = 'DELIVRY' "
            + "JOIN BuyDocumentLine bl ON bl.BuyDocumentId = b.PKey AND bl.Code = l.Code WHERE l.BuyDocumentId = :id "
            + "ORDER BY BaseBl ASC, Code ASC";

    private final NamedParameterJdbcTemplate jdbc;

    RequetesSuiviCommande(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Cumul> cumul(UUID bonCommande) {
        return jdbc.query(CUMUL, parametres(bonCommande), (rs, n) -> new Cumul(rs.getString("Code"),
                rs.getString("Description"), rs.getBigDecimal("Commande"), rs.getBigDecimal("Livre"),
                rs.getBigDecimal("Reste")));
    }

    List<Livraison> livraisons(UUID bonCommande) {
        return jdbc.query(SUIVI, parametres(bonCommande), (rs, n) -> new Livraison(rs.getString("Code"),
                rs.getString("Description"), rs.getBigDecimal("Commande"), rs.getString("NumeroBl"), jour(rs, "DateBl"),
                rs.getBigDecimal("Livre"), rs.getBigDecimal("Reste")));
    }

    private static Map<String, String> parametres(UUID bonCommande) {
        return Map.of("id", bonCommande.toString());
    }
}
