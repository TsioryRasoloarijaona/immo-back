package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Destinataire;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Lettres;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Personne;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.cadre;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.champs;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.sansBord;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.GRAS;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/**
 * LETTRES DE CONSULTATION (modèle OMRAN {@code BuySelectionConsultLetterList}) : une page par fournisseur consulté, écarté
 * compris ; texte du modèle repris mot pour mot, fautes comprises (FEATURE-imp5c-impression-dia.md, décision 2).
 */
final class LettresConsultationPdf {

    private static final DateTimeFormatter RETRAIT =
            DateTimeFormatter.ofPattern("EEEE dd/MM/yyyy 'à partir de' HH:mm", Locale.FRENCH);
    private static final DateTimeFormatter REMISE = DateTimeFormatter.ofPattern("EEEE dd/MM/yyyy 'avant' HH:mm", Locale.FRENCH);
    private static final String DOCUMENTS_OBLIGATOIRES = "DOCUMENTS OBLIGATOIRES";
    private static final String EMAIL = "Email :";
    private static final String FAX = "Fax :";

    private LettresConsultationPdf() {
    }

    static byte[] rendre(ImpressionDia d, String pied) {
        Lettres l = d.lettres();
        return MiseEnPagePdf.rendre(PageSize.A4, pied, doc -> {
            if (l.destinataires().isEmpty()) {
                ajouter(doc, paragraphe("Aucun fournisseur consulté.", NORMAL));
            }
            for (int i = 0; i < l.destinataires().size(); i++) {
                if (i > 0) {
                    doc.newPage();
                }
                lettre(doc, d, l.destinataires().get(i));
            }
        });
    }

    private static void lettre(Document doc, ImpressionDia d, Destinataire dest) {
        Lettres l = d.lettres();
        String lot = majuscules(d.fiche().description());
        PdfPTable entete = cadre(2);
        entete.addCell(sansBord(new PdfPCell(champs("À :", majuscules(dest.fournisseur()), "Attn. :", attn(dest.contact()),
                FAX, dest.fax(), EMAIL, dest.email(), "Date :", texte(d.fiche().dates().lancement()), "Pages :", "01 page"))));
        entete.addCell(sansBord(new PdfPCell(champs("Société :", majuscules(l.societe()), "De :", nom(l.responsableTechnique()),
                EMAIL, l.emailResponsableTechnique(), FAX, l.fax(), "Tél :", l.telephone()))));
        ajouter(doc, entete);
        texteSimple(doc, "[ ] Urgent   [ ] Pour avis   [ ] Commentaires   [ ] Réponse   [ ] Confidentiel");
        ajouter(doc, paragraphe("OPEARATION : " + champ(l.champsProjet(), "OPERATION"), SECTION));
        ajouter(doc, paragraphe("DEMANDE INTERNE D'ACHAT " + lot, SECTION));
        texteSimple(doc, "Messieurs,");
        texteSimple(doc, "Nous avons l'Honneur de vous informez que vous avez été présélectionnés pour participer à l'appel d'offre lot "
                + lot + " de l'opération citée en objet.");
        facultatif(doc, champ(l.champsProjet(), "DESCRIPTION"));
        texteSimple(doc, "Prière de bien vouloir retirer le dossier appel d'offre auprés du service technique "
                + majuscules(l.societe()) + ", " + texte(l.adresse()) + " et ce le " + date(l.retraitDossier(), RETRAIT) + " .");
        ajouter(doc, paragraphe("La remise des offres est prévue pour le " + date(l.remiseOffres(), REMISE) + " .", GRAS));
        texteSimple(doc, "Les documents suivants sont à remettre avec l'appel d'offre : - Classification de l'entreprise par le "
                + "ministère de l'habitat ou travaux public ou accusé de réception de dépôt du dossier. - Dossier de références.");
        Stream.of(champ(l.champsProjet(), DOCUMENTS_OBLIGATOIRES), champ(l.champsDia(), DOCUMENTS_OBLIGATOIRES),
                champ(l.champsDia(), "DETAILS TRAVAUX")).forEach(c -> facultatif(doc, c));
        texteSimple(doc, "Veuillez agréer, Messieurs, nos sincères salutations");
        PdfPTable signatures = cadre(2);
        signatures.setSpacingBefore(16);
        signatures.addCell(sansBord(nouvelleCellule("Directeur général\n" + nom(l.directeurGeneral()), false, true)));
        signatures.addCell(sansBord(nouvelleCellule("Directeur technique\n" + nom(l.responsableTechnique()), false, true)));
        ajouter(doc, signatures);
    }

    private static void texteSimple(Document doc, String texte) {
        ajouter(doc, paragraphe(texte, NORMAL));
    }

    // Champ spécifique vide : rien n'est imprimé (décision 2), pas de « — ».
    private static void facultatif(Document doc, String valeur) {
        if (!valeur.isBlank()) {
            texteSimple(doc, valeur);
        }
    }

    private static String champ(Map<String, String> champs, String nom) {
        return texte(champs.get(nom));
    }

    private static String date(LocalDateTime date, DateTimeFormatter format) {
        return date == null ? "" : format.format(date);
    }

    private static String nom(Personne p) {
        return p == null ? "" : (texte(p.titre()) + " " + texte(p.nom())).trim();
    }

    private static String attn(Personne p) {
        return p == null ? "" : (texte(p.titre()) + " " + majuscules(p.nom())).trim();
    }

    private static String majuscules(String valeur) {
        return texte(valeur).toUpperCase(Locale.FRENCH);
    }
}
