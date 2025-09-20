package com.example.calculadoracompleta // <-- ¡IMPORTANTE! Asegúrate de que este sea el nombre de tu paquete.

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CalculatorScreen()
                }
            }
        }
    }
}

@Composable
private fun CalculatorScreen() {
    // --- ESTADO ---
    // El string de la expresión y la posición del cursor son el núcleo del estado
    var expression by remember { mutableStateOf("") }
    var cursorPosition by remember { mutableStateOf(0) }

    // Estados adicionales para el resultado, errores, etc.
    val mc = remember { MathContext(16, RoundingMode.HALF_UP) }
    var previewResult by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var justEvaluated by remember { mutableStateOf(false) }

    // --- LÓGICA DE MANIPULACIÓN DE TEXTO ---

    fun resetAll() {
        expression = ""
        cursorPosition = 0
        previewResult = null
        error = null
        justEvaluated = false
    }

    // Inserta texto en la posición actual del cursor
    fun insertText(text: String) {
        if (justEvaluated) {
            expression = text
            cursorPosition = text.length
            justEvaluated = false
        } else {
            val left = expression.substring(0, cursorPosition)
            val right = expression.substring(cursorPosition)
            expression = left + text + right
            cursorPosition += text.length
        }
        error = null
    }

    // Borra el carácter a la izquierda del cursor
    fun deleteAtCursor() {
        if (justEvaluated) {
            resetAll()
            return
        }
        if (expression.isNotEmpty() && cursorPosition > 0) {
            val left = expression.substring(0, cursorPosition - 1)
            val right = expression.substring(cursorPosition)
            expression = left + right
            cursorPosition--
        }
    }

    // Función que recibe el clic desde la UI y actualiza la posición del cursor
    fun handleTextClick(offset: Int) {
        if (!justEvaluated) {
            // El 'offset' es la posición del clic en el string que incluye el '|'.
            // Lo convertimos a una posición en el string de datos real.
            val currentPipePosition = cursorPosition
            val newPosition = if (offset > currentPipePosition) offset - 1 else offset
            cursorPosition = newPosition.coerceIn(0, expression.length)
        }
    }

    // --- MOTOR DE CÁLCULO (Shunting-yard: Sin cambios, ya era robusto) ---

    fun normalizeForParsing(s: String): String = s.replace('×', '*').replace('÷', '/').replace('−', '-')

    @Throws(Exception::class)
    fun tokenize(input: String): List<String> {
        val s = normalizeForParsing(input).replace(" ", "")
        val tokens = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isDigit() || c == '.' -> {
                    var j = i
                    while (j < s.length && (s[j].isDigit() || s[j] == '.')) j++
                    tokens.add(s.substring(i, j))
                    i = j
                }
                c == '+' || c == '*' || c == '/' -> { tokens.add(c.toString()); i++ }
                c == '-' -> {
                    val prev = if (tokens.isEmpty()) null else tokens.last()
                    if (prev == null || prev == "(" || prev == "+" || prev == "-" || prev == "*" || prev == "/") {
                        tokens.add("u-")
                    } else tokens.add("-")
                    i++
                }
                c == '(' || c == ')' -> { tokens.add(c.toString()); i++ }
                else -> throw IllegalArgumentException("Carácter inválido: $c")
            }
        }
        return tokens
    }

    fun precedence(op: String): Int = when (op) { "u-" -> 4; "*", "/" -> 3; "+", "-" -> 2; else -> 0 }
    fun isLeftAssociative(op: String): Boolean = op != "u-"

    @Throws(Exception::class)
    fun toPostfix(tokens: List<String>): List<String> {
        val out = mutableListOf<String>()
        val stack = ArrayDeque<String>()
        for (t in tokens) {
            when {
                t.isEmpty() -> continue
                t[0].isDigit() -> out.add(t)
                t == "u-" || t == "+" || t == "-" || t == "*" || t == "/" -> {
                    while (stack.isNotEmpty()) {
                        val top = stack.first()
                        if (top == "(") break
                        val topPrec = precedence(top)
                        val tokPrec = precedence(t)
                        if ((isLeftAssociative(t) && tokPrec <= topPrec) || (!isLeftAssociative(t) && tokPrec < topPrec)) {
                            out.add(stack.removeFirst())
                        } else break
                    }
                    stack.addFirst(t)
                }
                t == "(" -> stack.addFirst(t)
                t == ")" -> {
                    while (stack.isNotEmpty() && stack.first() != "(") out.add(stack.removeFirst())
                    if (stack.isEmpty() || stack.first() != "(") throw IllegalArgumentException("Paréntesis desbalanceados")
                    stack.removeFirst()
                }
            }
        }
        while (stack.isNotEmpty()) {
            val top = stack.removeFirst()
            if (top == "(" || top == ")") throw IllegalArgumentException("Paréntesis desbalanceados")
            out.add(top)
        }
        return out
    }

    @Throws(Exception::class)
    fun evalPostfix(postfix: List<String>): BigDecimal {
        val stack = ArrayDeque<BigDecimal>()
        for (t in postfix) {
            when {
                t[0].isDigit() -> stack.addFirst(t.toBigDecimal())
                t == "u-" -> { if (stack.isEmpty()) throw IllegalArgumentException("Falta operando"); stack.addFirst(stack.removeFirst().negate()) }
                else -> {
                    if (stack.size < 2) throw IllegalArgumentException("Falta operando")
                    val b = stack.removeFirst(); val a = stack.removeFirst()
                    val r = when (t) {
                        "+" -> a.add(b, mc)
                        "-" -> a.subtract(b, mc)
                        "*" -> a.multiply(b, mc)
                        "/" -> {
                            if (b.compareTo(BigDecimal.ZERO) == 0) throw ArithmeticException("División por cero")
                            a.divide(b, 12, RoundingMode.HALF_UP)
                        }
                        else -> throw IllegalArgumentException("Operador desconocido")
                    }
                    stack.addFirst(r)
                }
            }
        }
        if (stack.size != 1) throw IllegalArgumentException("Sintaxis inválida")
        return stack.first()
    }

    fun tryEvaluate(expr: String): Pair<String?, String?> {
        try {
            if (expr.isBlank()) return Pair("", null)
            val open = expr.count { it == '(' }; val close = expr.count { it == ')' }
            val balanced = StringBuilder(expr).apply { repeat(open - close) { append(')') } }.toString()
            val value = evalPostfix(toPostfix(tokenize(balanced)))
            return Pair(value.stripTrailingZeros().toPlainString(), null)
        } catch (ae: ArithmeticException) { return Pair(null, ae.message)
        } catch (e: Exception) { return Pair(null, "Expresión inválida") }
    }

    fun onEquals() {
        val (res, err) = tryEvaluate(expression)
        if (err != null) { error = "Error: $err"; previewResult = null; return }
        if (res != null) { expression = res; cursorPosition = res.length; previewResult = null; error = null; justEvaluated = true }
    }

    LaunchedEffect(expression) {
        if (!justEvaluated) { val (res, err) = tryEvaluate(expression); previewResult = res; error = err }
    }

    // Prepara el string que se mostrará en pantalla, con el cursor visual '|'
    val expressionWithCursor = remember(expression, cursorPosition, justEvaluated) {
        if (justEvaluated) { expression }
        else { expression.substring(0, cursorPosition) + "|" + expression.substring(cursorPosition) }
    }

    CalculatorUI(
        expression = expressionWithCursor,
        display = if (error != null) error!! else previewResult ?: "",
        isError = error != null,
        onTextClick = ::handleTextClick,
        onDigit = { digit -> insertText(digit.toString()) },
        onDecimal = { insertText(".") },
        onClearAll = { resetAll() },
        onDelete = { deleteAtCursor() },
        onOpAdd = { insertText("+") },
        onOpSub = { insertText("-") },
        onOpMul = { insertText("*") },
        onOpDiv = { insertText("/") },
        onEquals = { onEquals() },
        onParen = { insertText("()") },
        onPercent = { insertText("%") }
    )
}

@Composable
private fun CalculatorUI(
    expression: String,
    display: String,
    isError: Boolean,
    onTextClick: (Int) -> Unit,
    onDigit: (Char) -> Unit,
    onDecimal: () -> Unit,
    onClearAll: () -> Unit,
    onDelete: () -> Unit,
    onPercent: () -> Unit,
    onOpAdd: () -> Unit,
    onOpSub: () -> Unit,
    onOpMul: () -> Unit,
    onOpDiv: () -> Unit,
    onEquals: () -> Unit,
    onParen: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 16.dp)) {
        // --- SECCIÓN DEL DISPLAY ---
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomEnd) {
            Column(horizontalAlignment = Alignment.End) {
                // Display del resultado/error
                Text(
                    text = display,
                    style = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.End,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(8.dp))
                // Display de la expresión (es clickeable)
                ClickableText(
                    text = AnnotatedString(expression),
                    style = TextStyle(fontSize = 52.sp, fontWeight = FontWeight.Normal, textAlign = TextAlign.End,
                        color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { offset -> onTextClick(offset) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- SECCIÓN DE BOTONES ---
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val buttonModifier = Modifier.weight(1f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalcButton("AC", buttonModifier.weight(2f), onClearAll)
                CalcButton("()", buttonModifier, onParen)
                OpButton("÷", buttonModifier, onOpDiv)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalcButton("7", buttonModifier) { onDigit('7') }
                CalcButton("8", buttonModifier) { onDigit('8') }
                CalcButton("9", buttonModifier) { onDigit('9') }
                OpButton("×", buttonModifier, onOpMul)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalcButton("4", buttonModifier) { onDigit('4') }
                CalcButton("5", buttonModifier) { onDigit('5') }
                CalcButton("6", buttonModifier) { onDigit('6') }
                OpButton("−", buttonModifier, onOpSub)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalcButton("1", buttonModifier) { onDigit('1') }
                CalcButton("2", buttonModifier) { onDigit('2') }
                CalcButton("3", buttonModifier) { onDigit('3') }
                OpButton("+", buttonModifier, onOpAdd)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalcButton("0", buttonModifier) { onDigit('0') }
                CalcButton(".", buttonModifier, onDecimal)
                CalcButton("⌫", buttonModifier, onDelete)
                OpButton("=", buttonModifier, onEquals)
            }
        }
    }
}

@Composable
fun RowScope.CalcButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(72.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) { Text(label, fontSize = 24.sp) }
}

@Composable
fun RowScope.OpButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(72.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) { Text(label, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
}