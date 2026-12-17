package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.TypeExport;
import com.tsix.immocrm.dto.achat.DocumentAchatListItemDto;
import com.tsix.immocrm.services.achat.RequetesSuiviCommande.Cumul;
import com.tsix.immocrm.services.achat.RequetesSuiviCommande.Livraison;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.PageSize;
import org.openpdf.text.pdf.PdfPTable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

import static com.tsix.immocrm.services.achat.document.PaiementApprouvePdfRenderer.bloc;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.TITRE;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.entete;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** « SUIVI DU BON DE COMMANDE » (modèle OMRAN {@code BuyOrderAndDeliveryLines}) : quantités seules, aucun montant. */
@Component
public class SuiviCommandePdfRenderer {

    private static final String CODE = "Code";
    private static final String DESCRIPTION = "Description";
    private static final String COMMANDEE = "Qté. commandée";
    private static final String LIVREE = "Qté. livrée";
    private static final String RESTE = "Reste à livrer";

    private final Clock horloge;

    public SuiviCommandePdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    public byte[] rendre(DocumentAchatListItemDto bonCommande, List<Cumul> cumul, List<Livraison> livraisons) {
        return MiseEnPagePdf.rendre(PageSize.A4, MiseEnPagePdf.editeLe(horloge), doc -> {
            ajouter(doc, paragraphe("SUIVI DU BON DE COMMANDE N°" + texte(bonCommande.code()), TITRE));
            ajouter(doc, paragraphe(texte(bonCommande.societeNom()), NORMAL));
            ajouter(doc, paragraphe(texte(bonCommande.dateDocument()), NORMAL));
            bloc(doc, "Cumul des livraisons", tableau(List.of(CODE, DESCRIPTION, COMMANDEE, LIVREE, RESTE),
                    cumul.stream().map(l -> List.of(texte(l.code()), texte(l.description()), nombre(l.commande()),
                            nombre(l.livre()), nombre(l.reste()))).toList()));
            bloc(doc, "Suivi des livraisons", tableau(List.of(CODE, DESCRIPTION, COMMANDEE, "N° B.L.", "Date B.L.",
                    LIVREE, RESTE), livraisons.stream().map(l -> List.of(texte(l.code()), texte(l.description()),
                    nombre(l.commande()), texte(l.numero()), texte(l.date()), nombre(l.livre()), nombre(l.reste())))
                    .toList()));
        });
    }

    /** Colonnes à partir de la 3ᵉ (quantités, N° et date de B.L.) alignées à droite. */
    private static PdfPTable tableau(List<String> colonnes, List<List<String>> lignes) {
        PdfPTable table = new PdfPTable(colonnes.size());
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        colonnes.forEach(c -> table.addCell(entete(c)));
        for (List<String> ligne : lignes) {
            for (int i = 0; i < ligne.size(); i++) {
                table.addCell(nouvelleCellule(ligne.get(i), i >= 2, false));
            }
        }
        return table;
    }

    private static String nombre(BigDecimal valeur) {
        return texte(valeur, TypeExport.NOMBRE);
    }
}
