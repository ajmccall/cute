import Foundation

/// The boards' interface text (docs/schema/local-game.md and online-game.md, Interface text), from the String
/// Catalog.
enum BoardText {
    static func side(_ color: PieceColor) -> String {
        switch color {
        case .white: String(localized: "White")
        case .black: String(localized: "Black")
        }
    }

    /// A number of whole points, with its unit: "1 point", "2 points".
    static func points(_ count: Int) -> String {
        String(localized: "\(count) points")
    }

    /// Half of a stake, with its unit. Half of one point is "½ point", or "half a point" when spoken.
    static func halfOf(_ stake: Int, spoken: Bool) -> String {
        guard stake == 1 else { return points(stake / 2) }
        return spoken ? String(localized: "half a point") : String(localized: "½ point")
    }

    /// A match total with its unit: "0 points", "1 point", "½ point", "4½ points".
    /// Spoken, a half is in words: "half a point", "4 and a half points".
    static func total(_ total: Points, spoken: Bool) -> String {
        guard total.hasHalf else { return points(total.whole) }
        let whole = total.whole
        if whole == 0 { return halfOf(1, spoken: spoken) }
        return spoken ? String(localized: "\(whole) and a half points") : String(localized: "\(whole)½ points")
    }

    /// A match total without its unit, for the match result: "16", "16½", or "½" alone.
    /// Spoken, a half is in words: "16 and a half", or "a half" alone.
    static func bareTotal(_ total: Points, spoken: Bool) -> String {
        let whole = total.whole
        guard total.hasHalf else { return String(localized: "\(whole)") }
        if whole == 0 { return spoken ? String(localized: "a half") : String(localized: "½") }
        return spoken ? String(localized: "\(whole) and a half") : String(localized: "\(whole)½")
    }

    static func pieceName(_ piece: Piece) -> String {
        let side = side(piece.color)
        return switch piece.kind {
        case .king: String(localized: "\(side) king")
        case .queen: String(localized: "\(side) queen")
        case .rook: String(localized: "\(side) rook")
        case .bishop: String(localized: "\(side) bishop")
        case .knight: String(localized: "\(side) knight")
        case .pawn: String(localized: "\(side) pawn")
        }
    }

    /// The name of a piece a pawn can become (`PieceKind.promotionChoices`).
    static func promotionChoice(_ kind: PieceKind) -> String {
        switch kind {
        case .queen: String(localized: "Queen")
        case .rook: String(localized: "Rook")
        case .bishop: String(localized: "Bishop")
        default: String(localized: "Knight")
        }
    }

    /// "{coordinate}, {occupant}", where the occupant is Empty or the piece's colour and name.
    static func squareLabel(_ square: Square, occupant: Piece?) -> String {
        let occupantText = occupant.map(pieceName) ?? String(localized: "Empty")
        let coordinate = square.coordinate
        return String(localized: "\(coordinate), \(occupantText)")
    }

    static func confirmResign(_ color: PieceColor) -> String {
        let side = side(color)
        return String(localized: "Resign as \(side)?")
    }

    /// "Captured by {side}: {pieces}", such as "Captured by White: 2 pawns, 1 knight", or
    /// "Captured by {side}: none".
    static func captures(_ captures: Captures, by color: PieceColor) -> String {
        let side = side(color)
        let groups = captures.groups(by: color)
        guard !groups.isEmpty else { return String(localized: "Captured by \(side): none") }
        // A list of units, such as "2 pawns, 1 knight", joined as the locale joins one.
        let pieces = groups.map { pieceCount($0.kind, $0.count) }.formatted(.list(type: .and, width: .narrow))
        return String(localized: "Captured by \(side): \(pieces)")
    }

    /// A number of captured pieces of one kind: "1 pawn", "2 knights".
    static func pieceCount(_ kind: PieceKind, _ count: Int) -> String {
        switch kind {
        case .pawn: String(localized: "\(count) pawns")
        case .knight: String(localized: "\(count) knights")
        case .bishop: String(localized: "\(count) bishops")
        case .rook: String(localized: "\(count) rooks")
        case .queen: String(localized: "\(count) queens")
        case .king: String(localized: "\(count) kings")
        }
    }

    /// The material lead: shown as "+{N}", spoken as "{side} ahead by {N} in material". Never in points.
    static func advantage(_ lead: MaterialLead, spoken: Bool) -> String {
        let amount = lead.amount
        guard spoken else { return String(localized: "+\(amount)") }
        let side = side(lead.side)
        return String(localized: "\(side) ahead by \(amount) in material")
    }
}
