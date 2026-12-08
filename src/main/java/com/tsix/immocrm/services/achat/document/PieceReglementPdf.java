package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.dto.tresorerie.DecaissementFicheDto;
import com.tsix.immocrm.dto.tresorerie.DecaissementLigneDto;
import com.tsix.immocrm.services.achat.RequetesImpressionReglement.EnTete;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.Locale;

import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/**
 * « Pièce de règlement » : remplissage d'un chèque / effet pré-imprimé, chaque texte à sa position en cm depuis le coin
 * haut-gauche (modèle OMRAN {@code StlSettlementDebitFrame}). Montant en lettres et RIB figurent aussi à l'horizontale.
 */
final class PieceReglementPdf {

    private static final float CM = 72f / 2.54f;
    private static final float PAGE_H = PageSize.A4.getHeight();
    private static final Font POLICE = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);
    private static final float DEMI_POLICE = 9 * 0.35f;

    private PieceReglementPdf() {
    }

    static byte[] rendre(DecaissementFicheDto fiche, EnTete e, String montantEnLettres) {
        ByteArrayOutputStream sortie = new ByteArrayOutputStream();
        try (Document document = new Document(PageSize.A4, 0, 0, 0, 0)) {
            PdfWriter writer = PdfWriter.getInstance(document, sortie);
            document.open();
            ecrire(writer.getDirectContent(), fiche.decaissement(), e, montantEnLettres);
            writer.setPageEmpty(false);
        } catch (DocumentException ex) {
            throw new IllegalStateException("Écriture de la pièce de règlement échouée", ex);
        }
        return sortie.toByteArray();
    }

    private static void ecrire(PdfContentByte c, DecaissementLigneDto d, EnTete e, String lettres) {
        String montant = (texte(d.montant()) + " " + texte(e.devise())).trim();
        String datePiece = texte(d.datePiece());
        String echeance = texte(d.echeance());
        String tiers = texte(d.tiers());
        String ville = texte(e.ville());
        horizontal(c, 8.8f, 1.2f, 0.6f, ville);
        horizontal(c, 5, 1.8f, 0.6f, echeance);
        horizontal(c, 8.8f, 1.8f, 0.6f, datePiece);
        horizontal(c, 13.2f, 1.8f, 0.6f, tiers);
        horizontal(c, 5, 2.7f, 0.6f, texte(e.rib()));
        horizontal(c, 13, 2.7f, 0.6f, montant);
        horizontal(c, 0.5f, 4.1f, 1, tiers);
        horizontal(c, 13, 4.1f, 0.6f, montant);
        horizontal(c, 5, 4.6f, 0.6f, tiers);
        horizontal(c, 0.6f, 5.2f, 0.6f, lettres);
        horizontal(c, 0.4f, 6, 0.6f, ville);
        horizontal(c, 3.3f, 6, 0.6f, datePiece);
        horizontal(c, 6, 6, 0.6f, echeance);
        horizontal(c, 8.5f, 6.7f, 0.6f, "Marchandise");
        horizontal(c, 0.4f, 7.1f, 0.6f, texte(e.rib()));
        horizontal(c, 12, 7.1f, 1.4f, texte(e.adresseAgence()));
        horizontal(c, 7.8f, 7.7f, 1.4f, texte(e.adresseCompte()));
        tourne(c, 7.8f, 0.4f, 0.8f, 3.6f, texte(d.montant()));
        tourne(c, 9.6f, 0.2f, 0.8f, 17, lettres);
        tourne(c, 10.4f, 0.8f, 0.6f, 14.6f, tiers.toUpperCase(Locale.FRENCH));
        tourne(c, 12.8f, 8.2f, 0.6f, 2.2f, datePiece);
        tourne(c, 12.8f, 10.6f, 0.6f, 2.2f, ville);
    }

    /** Ligne de base centrée verticalement dans la boîte (x, y, hauteur en cm). */
    private static void horizontal(PdfContentByte c, float x, float y, float h, String valeur) {
        ColumnText.showTextAligned(c, Element.ALIGN_LEFT, new Phrase(valeur, POLICE), x * CM,
                PAGE_H - (y + h / 2) * CM - DEMI_POLICE, 0);
    }

    /** Texte tourné de 90° (lu de bas en haut), partant du bas de la boîte. */
    private static void tourne(PdfContentByte c, float x, float y, float l, float h, String valeur) {
        ColumnText.showTextAligned(c, Element.ALIGN_LEFT, new Phrase(valeur, POLICE), (x + l / 2) * CM + DEMI_POLICE,
                PAGE_H - (y + h) * CM, 90);
    }
}
