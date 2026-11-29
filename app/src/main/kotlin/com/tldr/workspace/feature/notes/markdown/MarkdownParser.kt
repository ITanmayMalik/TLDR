package com.tldr.workspace.feature.notes.markdown

internal enum class ReaderKind { Text, Code, Checklist }

internal data class ReaderBlock(
    val start: Int,
    val end: Int,
    val kind: ReaderKind,
    val language: String = "",
    val checkbox: Int = -1,
    val checked: Boolean = false,
)

private val openingFence = Regex("^ {0,3}(\\u0060{3,}|~{3,})(.*)$")
internal val checklistLine = Regex("^ {0,3}[-*+] +\\[([ xX])] +")

/**
 * Splits Markdown into readable regions while preserving source offsets.
 * @param source Original note body in UTF-16.
 * @return Ordered nonoverlapping reading regions.
 */
internal fun readerBlocks(source: String): List<ReaderBlock> {
    if (source.isBlank()) return emptyList()
    val result = mutableListOf<ReaderBlock>()
    var ordinaryStart = 0
    var position = 0
    while (position < source.length) {
        val end = source.indexOf('\n', position).let { if (it < 0) source.length else it }
        val next = (end + 1).coerceAtMost(source.length)
        val line = source.substring(position, end).trimEnd('\r')
        val opening = openingFence.matchEntire(line)
        val checklist = checklistLine.find(line)
        when {
            opening != null -> {
                if (ordinaryStart < position) result.add(ReaderBlock(ordinaryStart, position, ReaderKind.Text))
                val marker = opening.groupValues[1]
                val language = opening.groupValues[2].trim().takeWhile { !it.isWhitespace() }.take(30)
                var cursor = next
                var endOfCode = source.length
                while (cursor < source.length) {
                    val lineEnd = source.indexOf('\n', cursor).let { if (it < 0) source.length else it }
                    val closing = source.substring(cursor, lineEnd).trim()
                    if (closing.length >= marker.length && closing.all { it == marker[0] }) {
                        endOfCode = cursor
                        cursor = (lineEnd + 1).coerceAtMost(source.length)
                        break
                    }
                    cursor = (lineEnd + 1).coerceAtMost(source.length)
                }
                result.add(ReaderBlock(next, endOfCode, ReaderKind.Code, language))
                position = cursor
                ordinaryStart = cursor
            }
            checklist != null -> {
                if (ordinaryStart < position) result.add(ReaderBlock(ordinaryStart, position, ReaderKind.Text))
                val marker = checklist.groups[1]!!
                result.add(ReaderBlock(
                    start = position + checklist.range.last + 1, end = position + line.length,
                    kind = ReaderKind.Checklist, checkbox = position + marker.range.first,
                    checked = marker.value != " ",
                ))
                position = next
                ordinaryStart = next
            }
            else -> position = next
        }
    }
    if (ordinaryStart < source.length) result.add(ReaderBlock(ordinaryStart, source.length, ReaderKind.Text))
    return result.filter { it.kind != ReaderKind.Text || source.substring(it.start, it.end).isNotBlank() }
}
