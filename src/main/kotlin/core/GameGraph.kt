package core

/**
 * Lightweight optional state graph useful for debugging and inspection.
 */
class GameGraph {
    private val adjacency = LinkedHashMap<StateNode, MutableList<Pair<StateNode, Double>>>()

    fun addState(node: StateNode) {
        adjacency.computeIfAbsent(node) { mutableListOf() }
    }

    fun addTransition(from: StateNode, to: StateNode, weight: Double = 0.0) {
        val edges = adjacency.computeIfAbsent(from) { mutableListOf() }
        adjacency.computeIfAbsent(to) { mutableListOf() }
        edges += to to weight
    }

    fun getGraph(): Map<StateNode, List<Pair<StateNode, Double>>> = adjacency
}
