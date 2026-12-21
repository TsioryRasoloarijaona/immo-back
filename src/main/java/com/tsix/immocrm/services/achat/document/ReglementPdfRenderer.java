package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.dto.tresorerie.DecaissementFicheDto;
import com.tsix.immocrm.dto.tresorerie.DecaissementFicheDto.LigneDecaissementDto;
import com.tsix.immocrm.dto.tresorerie.DecaissementLigneDto;
import com.tsix.immocrm.dto.tresorerie.SaisieDecaissementDto;
import com.tsix.immocrm.services.achat.RequetesImpressionReglement;
import com.tsix.immocrm.services.achat.RequetesImpressionReglement.EnTete;
import com.tsix.immocrm.services.achat.RequetesImpressionReglement.Piece;
import com.tsix.immocrm.services.dossier.document.NombreEnLettresFr;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.TITRE;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.entete;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF d'un décaissement : modèles OMRAN {@code StlSettlementDebit*} (FEATURE-imp2-impression-reglements.md R4). */
@Component
public class ReglementPdfRenderer {

    private static final Piece SANS_PIECE = new Piece(null, null, null, null, null, null, null);
    private static final String SEPARATEUR = ", ";

    private final RequetesImpressionReglement requetes;
    private final Clock horloge;

    public ReglementPdfRenderer(RequetesImpressionReglement requetes, Clock horlogeMetier) {
        this.requetes = requetes;
        this.horloge = horlogeMetier;
    }

    public byte[] fiche(DecaissementFicheDto fiche) {
        DecaissementLigneDto d = fiche.decaissement();
        EnTete e = requetes.enTete(d.id());
        Map<UUID, Piece> pieces = pieces(fiche);
        return MiseEnPagePdf.rendre(PageSize.A4, MiseEnPagePdf.editeLe(horloge), doc -> {
            titre(doc, "Pièce de règlement");
            section(doc, "ENTÊTE");
            PdfPTable entete = cadre(3);
            entete.addCell(sansBord(champs("Entité juridique", d.societe(), "Date pièce", texte(d.datePiece()),
                    "Date échéance", texte(d.echeance()), "Type", d.type(), "Référence", fiche.saisie().reference(),
                    "Banque", d.banque(), "Pièce remise", coche(e.remis()), "Date remise au siège",
                    texte(e.dateRemise()), "Pointée", coche("POINTED".equals(d.statut())), "Date pointage",
                    texte(d.datePointage()))));
            entete.addCell(sansBord(champs("Montant", texte(d.montant()), "Montant affecté",
                    texte(d.montantAffecte()), "Reste à affecter", texte(d.resteAAffecter()), "Notes", fiche.notes())));
            entete.addCell(sansBord(champs("Tiers", d.tiers(), "Tiers payeur", e.payeur(), "Tiers autrui",
                    e.tiersAutrui(), "Notaire", e.notaire())));
            ajouter(doc, entete);
            section(doc, "AFFECTATIONS");
            ajouter(doc, tableau(List.of("Date", "Description", "Montant aff."), fiche.lignes().stream()
                    .map(l -> List.of(texte(piece(pieces, l).date()), texte(l.piece().libelle()),
                            texte(l.montantAffecte()))).toList()));
            section(doc, "DOCUMENTS JOINTS");
            ajouter(doc, tableau(List.of("Types de fichiers attachés"),
                    e.documentsJoints().stream().map(List::of).toList()));
        });
    }

    public byte[] pieceReglement(DecaissementFicheDto fiche) {
        return PieceReglementPdf.rendre(fiche, requetes.enTete(fiche.decaissement().id()), lettres(fiche));
    }

    public byte[] recu(DecaissementFicheDto fiche) {
        DecaissementLigneDto d = fiche.decaissement();
        EnTete e = requetes.enTete(d.id());
        Map<UUID, Piece> pieces = pieces(fiche);
        return MiseEnPagePdf.rendre(PageSize.A4, doc -> {
            ajouter(doc, paragraphe(texte(d.societe()), SECTION));
            Stream.of(e.adresse1(), e.adresse2(), e.adresse3(), "Matricule Fiscale : " + texte(e.matricule()),
                            "N° téléphone : " + texte(e.telephone()), "N° télécopie : " + texte(e.telecopie()))
                    .filter(Objects::nonNull).forEach(ligne -> ajouter(doc, paragraphe(ligne, NORMAL)));
            ajouter(doc, aDroite(texte(e.ville()) + " le, " + texte(d.datePiece())));
            ajouter(doc, aDroite(texte(d.montant())));
            titre(doc, ("RECU N° " + texte(fiche.codeRecu())).trim());
            ligne(doc, "Fournisseur : ", majuscules(d.tiers()));
            ligne(doc, "Objet : ", "");
            fiche.lignes().forEach(l -> ajouter(doc, paragraphe(objet(l, piece(pieces, l)), NORMAL)));
            ligne(doc, "Montant : ", majuscules(lettres(fiche)));
            ligne(doc, "Modalité de paiement : ", majuscules(d.description()));
            ajouter(doc, signatures("Direction Technique", "Service Financier", "Service Comptabilité"));
        });
    }

    public byte[] proposition(DecaissementFicheDto fiche) {
        DecaissementLigneDto d = fiche.decaissement();
        SaisieDecaissementDto s = fiche.saisie();
        EnTete e = requetes.enTete(d.id());
        Map<UUID, Piece> pieces = pieces(fiche);
        return MiseEnPagePdf.rendre(PageSize.A4, doc -> {
            ajouter(doc, paragraphe(texte(d.societe()), SECTION));
            titre(doc, ("PROPOSITION DE PAIEMENT N° " + texte(s.codeFeuillePaiement())).trim());
            ligne(doc, "Projet : ", distincts(fiche.lignes().stream().map(LigneDecaissementDto::projet)));
            ligne(doc, "Catégorie : ", distincts(fiche.lignes().stream().map(l -> piece(pieces, l).categorie())));
            ligne(doc, "FOURNISSEUR (CODE) : ", texte(d.tiers()) + " (" + texte(e.codeComptableTiers()) + ")");
            section(doc, "FACTURES");
            ajouter(doc, tableau(List.of("Date", "N°", "BO N°", "Net à payer", "Payé", "Notes"),
                    fiche.lignes().stream().map(l -> facture(l, piece(pieces, l))).toList()));
            ajouter(doc, tableau(List.of("MONTANT BRUT", "TAUX RETENUE", "RETENUE", "MONTANT NET"),
                    List.of(List.of(texte(s.montant()), taux(s.tauxRs()), texte(s.montantRs()),
                            texte(s.montantNet())))));
            ajouter(doc, tableau(List.of("N° CHEQUE / VIREMENT", "BANQUE", "DATE VALEUR", "ATTESTATION RAS N°",
                    "DATE DECLARATION RAS"), List.of(List.of(texte(s.reference()), texte(d.banque()),
                    texte(d.datePointage()), texte(s.codeFeuilleRs()), texte(s.dateDeclarationRs())))));
            ajouter(doc, signatures("DIRECTION ADMINISTRATIVE ET FINANCIERE", "DIRECTION GENERALE"));
        });
    }

    public byte[] cras(DecaissementFicheDto fiche) {
        return CrasPdf.rendre(requetes.retenue(fiche.decaissement().id()));
    }

    private Map<UUID, Piece> pieces(DecaissementFicheDto fiche) {
        return requetes.pieces(fiche.lignes().stream().map(LigneDecaissementDto::id).toList());
    }

    private static Piece piece(Map<UUID, Piece> pieces, LigneDecaissementDto ligne) {
        return pieces.getOrDefault(ligne.id(), SANS_PIECE);
    }

    private static String lettres(DecaissementFicheDto fiche) {
        return NombreEnLettresFr.montant(fiche.decaissement().montant(), "dirham", "centime");
    }

    private static String objet(LigneDecaissementDto l, Piece p) {
        String libelle = Stream.of(p.categorie(), p.notes(), l.lot(), l.projet())
                .filter(v -> v != null && !v.isBlank()).reduce((a, b) -> a + " " + b).orElse("");
        return majuscules(libelle) + " : " + texte(l.montantAffecte());
    }

    private static List<String> facture(LigneDecaissementDto l, Piece p) {
        return List.of(texte(p.date()), texte(p.numero() == null ? l.piece().libelle() : p.numero()),
                texte(p.bonCommande()), texte(p.netAPayer()), texte(l.montantAffecte()), texte(p.notes()));
    }

    private static String distincts(Stream<String> valeurs) {
        return String.join(SEPARATEUR, valeurs.filter(v -> v != null && !v.isBlank()).distinct().toList());
    }

    static String taux(BigDecimal fraction) {
        return fraction == null ? "" : texte(fraction.movePointRight(2)) + " %";
    }

    private static String majuscules(String valeur) {
        return texte(valeur).toUpperCase(Locale.FRENCH);
    }

    static String coche(boolean valeur) {
        return valeur ? "[X]" : "[ ]";
    }

    static void titre(Document doc, String texte) {
        Paragraph titre = paragraphe(texte, TITRE);
        titre.setAlignment(Element.ALIGN_CENTER);
        titre.setSpacingBefore(8);
        titre.setSpacingAfter(8);
        ajouter(doc, titre);
    }

    static void section(Document doc, String texte) {
        Paragraph p = paragraphe(texte, SECTION);
        p.setSpacingBefore(8);
        p.setSpacingAfter(4);
        ajouter(doc, p);
    }

    static void ligne(Document doc, String libelle, String valeur) {
        Paragraph p = paragraphe(libelle, SECTION);
        p.add(paragraphe(valeur, NORMAL));
        p.setSpacingBefore(4);
        ajouter(doc, p);
    }

    private static Paragraph aDroite(String texte) {
        Paragraph p = paragraphe(texte, NORMAL);
        p.setAlignment(Element.ALIGN_RIGHT);
        return p;
    }

    /** Couples libellé / valeur sur deux colonnes. */
    static PdfPTable champs(String... libellesValeurs) {
        PdfPTable table = cadre(2);
        for (int i = 0; i < libellesValeurs.length; i += 2) {
            table.addCell(sansBord(nouvelleCellule(libellesValeurs[i], false, true)));
            table.addCell(sansBord(nouvelleCellule(texte(libellesValeurs[i + 1]), false, false)));
        }
        return table;
    }

    static PdfPTable tableau(List<String> entetes, List<List<String>> lignes) {
        return tableau(entetes, lignes, entetes.size());
    }

    /** Colonnes d'indice ≥ {@code premiereADroite} (montants) alignées à droite. */
    static PdfPTable tableau(List<String> entetes, List<List<String>> lignes, int premiereADroite) {
        PdfPTable table = cadre(entetes.size());
        table.setHeaderRows(1);
        entetes.forEach(t -> table.addCell(entete(t)));
        lignes.forEach(l -> {
            for (int i = 0; i < l.size(); i++) {
                table.addCell(nouvelleCellule(l.get(i), i >= premiereADroite, false));
            }
        });
        return table;
    }

    private static PdfPTable signatures(String... services) {
        PdfPTable table = cadre(services.length);
        table.setSpacingBefore(24);
        for (String service : services) {
            PdfPCell cellule = entete(service);
            cellule.setHorizontalAlignment(Element.ALIGN_CENTER);
            table.addCell(cellule);
        }
        for (int i = 0; i < services.length; i++) {
            PdfPCell vide = nouvelleCellule("", false, false);
            vide.setFixedHeight(60);
            table.addCell(vide);
        }
        return table;
    }

    static PdfPTable cadre(int colonnes) {
        PdfPTable table = new PdfPTable(colonnes);
        table.setWidthPercentage(100);
        table.setSpacingBefore(4);
        return table;
    }

    static PdfPCell sansBord(PdfPCell cellule) {
        cellule.setBorder(Rectangle.NO_BORDER);
        return cellule;
    }

    private static PdfPCell sansBord(PdfPTable table) {
        return sansBord(new PdfPCell(table));
    }
}
