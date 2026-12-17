# ImpressionsDemandeAchatController

## lister

États OMRAN (`AdmReportData` des appels d'offres) imprimables pour une demande d'achat (DIA), dans l'ordre OMRAN : `fiche` (FICHE), `comparaison` (COMPARAISON), `ouverture-plis` (TABLEAU D'OUVERTURE DES PLIS), `choix-fournisseur` (CHOIX DU FOURNISSEUR). Tous gardés par le droit `Yes.Buy.Front.CallOfTender.BuySelectionList.toolPrint` ; droit absent → liste vide, jamais 403. Filtre OMRAN : un état lié à l'entité de la DIA par `StrReport` n'est proposé que s'il est aussi lié au statut courant par `StrStatusReport` ; un état non lié à l'entité est toujours proposé. Procédure confidentielle et compte sans `Yes.Buy.Front.CallOfTender.BuySelectionList.IsConfidential` → liste vide. La DIA doit être lisible par la fiche `GET /api/achat/demandes-achat/{id}` : 404 sinon. Voir `instructions/FEATURE-imp5b-impression-dia.md`.

## imprimer

Ordre des refus : 404 DIA inconnue ou hors périmètre → 404 code inconnu ou non proposé par le filtre OMRAN → 403 procédure confidentielle sans le droit `IsConfidential`, ou droit d'impression absent. Nom du fichier : `<code>-<code de la DIA>.pdf` (`/` remplacé par `-`).
