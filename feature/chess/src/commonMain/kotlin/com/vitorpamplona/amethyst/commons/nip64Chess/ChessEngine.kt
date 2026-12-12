/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.nip64Chess

import androidx.compose.runtime.Immutable
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.CastleRight
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import com.vitorpamplona.quartz.nip64Chess.CastlingRights
import com.vitorpamplona.quartz.nip64Chess.ChessPiece
import com.vitorpamplona.quartz.nip64Chess.ChessPosition
import com.vitorpamplona.quartz.nip64Chess.Color
import com.vitorpamplona.quartz.nip64Chess.PieceType
import com.github.bhlangonijr.chesslib.PieceType as LibPieceType

/**
 * Move validation and generation for live NIP-64 games, on kchesslib (Kotlin Multiplatform), so
 * every platform plays by the same rules.
 *
 * Maintains its own SAN history because chesslib's Move.toString() returns
 * UCI/coordinate notation (e.g. "e2e4") rather than proper SAN (e.g. "e4").
 */
class ChessEngine {
    private val board = Board()
    private val sanHistory = mutableListOf<String>()

    fun getFen(): String = board.fen

    fun loadFen(fen: String) {
        board.loadFromFen(fen)
        sanHistory.clear()
    }

    fun reset() {
        board.loadFromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
        sanHistory.clear()
    }

    fun makeMove(san: String): MoveResult =
        try {
            val normalized = normalizeSan(san)
            if (doLegalSanMove(normalized)) {
                // Store the normalized SAN, not the original
                sanHistory.add(normalized)
                MoveResult(
                    success = true,
                    san = normalized,
                    position = boardToPosition(),
                )
            } else {
                MoveResult(
                    success = false,
                    error = "Invalid move: $san",
                )
            }
        } catch (e: Exception) {
            MoveResult(
                success = false,
                error = e.message ?: "Unknown error making move $san",
            )
        }

    /**
     * Plays [san] only if it is a legal move here. chesslib's `doMove(String)` parses the SAN and
     * applies it without checking legality, so after 1. e4 it lets Black's e-pawn jump to e4 and
     * take White's pawn. Every move received from a relay goes through here, so the parsed move
     * is checked against the legal moves and taken back when it is not one of them.
     */
    private fun doLegalSanMove(san: String): Boolean {
        val legal = board.legalMoves()
        if (!board.doMove(san)) return false
        val applied = board.undoMove() ?: return false
        return applied in legal && board.doMove(applied)
    }

    /**
     * Normalize SAN notation for interoperability with different chess clients.
     *
     * Handles:
     * - Castling with zeros: 0-0 → O-O, 0-0-0 → O-O-O (preserving +/# suffix)
     * - Annotation symbols: strips trailing !, ?, !!, ??, !?, ?!
     */
    private fun normalizeSan(san: String): String {
        var s = san.trim()

        // Strip trailing annotation characters (!, ?, and combinations)
        while (s.isNotEmpty() && (s.last() == '!' || s.last() == '?')) {
            s = s.dropLast(1)
        }

        // Normalize castling with zeros to letters
        // Handle 0-0-0 before 0-0 to avoid partial match
        s =
            s
                .replace("0-0-0", "O-O-O")
                .replace("0-0", "O-O")

        return s
    }

    fun makeMove(
        from: String,
        to: String,
        promotion: PieceType? = null,
    ): MoveResult =
        try {
            val fromSquare = Square.fromValue(from.uppercase())
            val toSquare = Square.fromValue(to.uppercase())

            val promotionPiece =
                when (promotion) {
                    PieceType.QUEEN -> if (board.sideToMove == Side.WHITE) Piece.WHITE_QUEEN else Piece.BLACK_QUEEN
                    PieceType.ROOK -> if (board.sideToMove == Side.WHITE) Piece.WHITE_ROOK else Piece.BLACK_ROOK
                    PieceType.BISHOP -> if (board.sideToMove == Side.WHITE) Piece.WHITE_BISHOP else Piece.BLACK_BISHOP
                    PieceType.KNIGHT -> if (board.sideToMove == Side.WHITE) Piece.WHITE_KNIGHT else Piece.BLACK_KNIGHT
                    else -> Piece.NONE
                }

            val move = Move(fromSquare, toSquare, promotionPiece)

            if (board.legalMoves().contains(move)) {
                val san = computeSan(move)
                board.doMove(move)
                sanHistory.add(san)
                MoveResult(
                    success = true,
                    san = san,
                    position = boardToPosition(),
                )
            } else {
                MoveResult(
                    success = false,
                    error = "Illegal move: $from to $to",
                )
            }
        } catch (e: Exception) {
            MoveResult(
                success = false,
                error = e.message ?: "Unknown error making move $from to $to",
            )
        }

    fun getLegalMoves(): List<String> = board.legalMoves().map { it.toString() }

    fun getLegalMovesFrom(square: String): List<String> {
        val sq = Square.fromValue(square.uppercase())
        return board
            .legalMoves()
            .filter { it.from == sq }
            .map { it.to.toString().lowercase() }
    }

    fun isLegalMove(san: String): Boolean =
        try {
            if (doLegalSanMove(normalizeSan(san))) {
                board.undoMove()
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }

    fun isLegalMove(
        from: String,
        to: String,
        promotion: PieceType? = null,
    ): Boolean =
        try {
            val fromSquare = Square.fromValue(from.uppercase())
            val toSquare = Square.fromValue(to.uppercase())

            val promotionPiece =
                when (promotion) {
                    PieceType.QUEEN -> if (board.sideToMove == Side.WHITE) Piece.WHITE_QUEEN else Piece.BLACK_QUEEN
                    PieceType.ROOK -> if (board.sideToMove == Side.WHITE) Piece.WHITE_ROOK else Piece.BLACK_ROOK
                    PieceType.BISHOP -> if (board.sideToMove == Side.WHITE) Piece.WHITE_BISHOP else Piece.BLACK_BISHOP
                    PieceType.KNIGHT -> if (board.sideToMove == Side.WHITE) Piece.WHITE_KNIGHT else Piece.BLACK_KNIGHT
                    else -> Piece.NONE
                }

            val move = Move(fromSquare, toSquare, promotionPiece)
            board.legalMoves().contains(move)
        } catch (_: Exception) {
            false
        }

    fun isCheckmate(): Boolean = board.isMated

    fun isStalemate(): Boolean = board.isStaleMate

    fun isInCheck(): Boolean = board.isKingAttacked

    fun undoMove() {
        board.undoMove()
        if (sanHistory.isNotEmpty()) {
            sanHistory.removeAt(sanHistory.lastIndex)
        }
    }

    fun getPosition(): ChessPosition = boardToPosition()

    fun getSideToMove(): Color =
        when (board.sideToMove) {
            Side.WHITE -> Color.WHITE
            Side.BLACK -> Color.BLACK
        }

    fun getMoveHistory(): List<String> = sanHistory.toList()

    /**
     * Compute proper SAN notation for a move BEFORE it is applied to the board.
     * Handles pieces, pawns, castling, captures, promotion, disambiguation, check/checkmate.
     */
    private fun computeSan(move: Move): String {
        val fromSquare = move.from
        val toSquare = move.to
        val piece = board.getPiece(fromSquare)
        val pt = piece.pieceType ?: return move.toString()
        val promotionPiece = move.promotion

        // Castling
        if (pt == LibPieceType.KING) {
            val fileDiff = toSquare.file.ordinal - fromSquare.file.ordinal
            if (fileDiff == 2) {
                val suffix = checkSuffixAfterMove(move)
                return "O-O$suffix"
            }
            if (fileDiff == -2) {
                val suffix = checkSuffixAfterMove(move)
                return "O-O-O$suffix"
            }
        }

        val sb = StringBuilder()
        val epTarget = board.enPassantTarget
        val isCapture =
            board.getPiece(toSquare) != Piece.NONE ||
                (
                    pt == LibPieceType.PAWN &&
                        epTarget != Square.NONE &&
                        toSquare == epTarget
                )

        if (pt != LibPieceType.PAWN) {
            sb.append(sanSymbol(pt))

            // Disambiguation: check if other pieces of same type can reach the same square
            val ambiguous =
                board.legalMoves().filter {
                    it.to == toSquare &&
                        board.getPiece(it.from).pieceType == pt &&
                        it.from != fromSquare
                }

            if (ambiguous.isNotEmpty()) {
                val sameFile = ambiguous.any { it.from.file == fromSquare.file }
                val sameRank = ambiguous.any { it.from.rank == fromSquare.rank }
                when {
                    !sameFile -> {
                        sb.append(fileChar(fromSquare))
                    }

                    !sameRank -> {
                        sb.append(rankChar(fromSquare))
                    }

                    else -> {
                        sb.append(fileChar(fromSquare))
                        sb.append(rankChar(fromSquare))
                    }
                }
            }
        } else if (isCapture) {
            // Pawn captures include the source file
            sb.append(fileChar(fromSquare))
        }

        if (isCapture) sb.append('x')

        sb.append(toSquare.toString().lowercase())

        // Promotion
        if (promotionPiece != Piece.NONE) {
            sb.append('=')
            val promType = promotionPiece.pieceType
            if (promType != null) sb.append(sanSymbol(promType))
        }

        // Check/checkmate suffix
        sb.append(checkSuffixAfterMove(move))

        return sb.toString()
    }

    /**
     * Temporarily apply a move to check for check/checkmate, then undo.
     */
    private fun checkSuffixAfterMove(move: Move): String {
        board.doMove(move)
        val suffix =
            when {
                board.isMated -> "#"
                board.isKingAttacked -> "+"
                else -> ""
            }
        board.undoMove()
        return suffix
    }

    private fun sanSymbol(pt: LibPieceType): String =
        when (pt) {
            LibPieceType.KING -> "K"
            LibPieceType.QUEEN -> "Q"
            LibPieceType.ROOK -> "R"
            LibPieceType.BISHOP -> "B"
            LibPieceType.KNIGHT -> "N"
            else -> ""
        }

    private fun fileChar(square: Square): Char = 'a' + square.file.ordinal

    private fun rankChar(square: Square): Char = '1' + square.rank.ordinal

    /**
     * Convert kchesslib Board to our ChessPosition model
     */
    private fun boardToPosition(): ChessPosition {
        val positionArray = Array(8) { Array<ChessPiece?>(8) { null } }

        for (rank in 0..7) {
            for (file in 0..7) {
                val square = Square.squareAt(rank * 8 + file)
                val piece = board.getPiece(square)

                if (piece != Piece.NONE) {
                    val pieceType =
                        when (piece.pieceType) {
                            LibPieceType.KING -> PieceType.KING
                            LibPieceType.QUEEN -> PieceType.QUEEN
                            LibPieceType.ROOK -> PieceType.ROOK
                            LibPieceType.BISHOP -> PieceType.BISHOP
                            LibPieceType.KNIGHT -> PieceType.KNIGHT
                            LibPieceType.PAWN -> PieceType.PAWN
                            else -> PieceType.PAWN
                        }

                    val color =
                        when (piece.pieceSide) {
                            Side.WHITE -> Color.WHITE
                            Side.BLACK -> Color.BLACK
                            else -> Color.WHITE
                        }

                    positionArray[rank][file] = ChessPiece(pieceType, color)
                }
            }
        }

        return ChessPosition(
            board = positionArray,
            activeColor = getSideToMove(),
            moveNumber = board.moveCounter,
            castlingRights =
                CastlingRights(
                    whiteKingSide = board.getCastleRight(Side.WHITE).hasKingSide(),
                    whiteQueenSide = board.getCastleRight(Side.WHITE).hasQueenSide(),
                    blackKingSide = board.getCastleRight(Side.BLACK).hasKingSide(),
                    blackQueenSide = board.getCastleRight(Side.BLACK).hasQueenSide(),
                ),
            // The square the pawn passed over, as in FEN and quartz's SanReplay; chesslib's
            // enPassantTarget is the pawn itself.
            enPassantSquare =
                board.enPassant
                    .takeIf { it != Square.NONE }
                    ?.toString()
                    ?.lowercase(),
            halfMoveClock = board.halfMoveCounter,
        )
    }
}

/**
 * Result of attempting a chess move
 */
@Immutable
data class MoveResult(
    val success: Boolean,
    val san: String? = null, // Move in SAN notation if successful
    val position: ChessPosition? = null, // Resulting position if successful
    val error: String? = null, // Error message if unsuccessful
)

private fun CastleRight?.hasKingSide() = this == CastleRight.KING_SIDE || this == CastleRight.KING_AND_QUEEN_SIDE

private fun CastleRight?.hasQueenSide() = this == CastleRight.QUEEN_SIDE || this == CastleRight.KING_AND_QUEEN_SIDE
