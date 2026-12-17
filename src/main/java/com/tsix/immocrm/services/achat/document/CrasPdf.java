package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.services.achat.RequetesImpressionReglement.Retenue;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.pdf.PdfPTable;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.ligne;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.sansBord;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.taux;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.entete;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Certificat de retenue à la source : modèle OMRAN {@code StlSettlementDebitCRAS} (FEATURE-imp2bis-cras.md). */
final class CrasPdf {

    private static final DateTimeFormatter MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH);
    private static final String ADRESSE = "Adresse : ";
    private static final float[] LARGEURS = {9.4f, 3.4f, 2.8f, 3.4f};
    private static final String RUBRIQUES = """
            - Montant payés au titre des marchés (%s) dont TVA

            - Honoraire, commission, courtage, vacation et loyers
               Redevances
            - Revenues des comptes spéciaux d’épargne ouverts auprès
               des banques

            - Revenues des capitaux mobiliers

            - Revenus des bons de caisse au porteur""";

    private CrasPdf() {
    }

    static byte[] rendre(Retenue r) {
        String date = texte(r.date());
        return MiseEnPagePdf.rendre(PageSize.A4, doc -> {
            PdfPTable entete = ReglementPdfRenderer.cadre(2);
            entete.addCell(sansBord(nouvelleCellule("""
                    REPUBLIQUE TUNISIENNE
                    MINISTERE DU PLAN ET DES FINANCES
                    DIRECTION GENERALE
                    DU CONTROLE FISCAL""", false, true)));
            entete.addCell(sansBord(nouvelleCellule("""
                    CERTIFICAT DE RETENUE D’IMPOT
                    SUR LE REVENU
                    OU D’IMPOTS SUR LES SOCIETES""", false, true)));
            ajouter(doc, entete);
            ajouter(doc, paragraphe(("N° " + texte(r.numero())).trim(), NORMAL));
            ajouter(doc, paragraphe("Retenue effectuée le " + date + ".\nou pendant le mois de "
                    + (r.date() == null ? "" : MOIS.format(r.date())) + ".", NORMAL));
            section(doc, "A - ORGANISME PAYEUR :");
            ligne(doc, "Matricule fiscal ", texte(r.matricule()));
            ligne(doc, "Dénomination de la personne ou de l’organisme payeur : ", texte(r.societe()));
            ligne(doc, ADRESSE, r.adresseSociete());
            ajouter(doc, retenues(r));
            section(doc, "C- BENEFICIAIRE");
            ligne(doc, r.personne() ? "N° CIN ou CS/Pas pour les étrangers " : "Matricule fiscal ",
                    texte(r.identifiantTiers()));
            ligne(doc, "Nom, Prénom ou raison sociale : ", texte(r.tiers()));
            ligne(doc, ADRESSE, r.adresseTiers());
            signature(doc, r, date);
        });
    }

    private static PdfPTable retenues(Retenue r) {
        PdfPTable table = new PdfPTable(LARGEURS);
        table.setWidthPercentage(100);
        table.setSpacingBefore(12);
        List.of("B - RETENUES EFFECTUEES SUR :", "MONTANT BRUT", "RETENUE", "MONTANT NET")
                .forEach(t -> table.addCell(entete(t)));
        List<String> montants = List.of(texte(r.brut()), texte(r.retenue()), texte(r.net()));
        for (String libelle : List.of(RUBRIQUES.formatted(taux(r.taux())), "TOTAL GENERAL")) {
            table.addCell(nouvelleCellule(libelle, false, false));
            montants.forEach(m -> table.addCell(nouvelleCellule(m, true, false)));
        }
        return table;
    }

    private static void signature(Document doc, Retenue r, String date) {
        ajouter(doc, paragraphe(" ", NORMAL));
        ajouter(doc, paragraphe("""
                Je soussigné, certifie exacts les renseignements figurant sur le présent certificat et m’expose aux \
                sanctions prévues par la loi pour toute inexactitude.""", NORMAL));
        ajouter(doc, paragraphe("A " + texte(r.villeSociete()) + " le " + date, NORMAL));
        ajouter(doc, paragraphe("Cachet et signature du payeur", NORMAL));
    }
}
