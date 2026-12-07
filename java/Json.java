import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Leitor de JSON mínimo (objetos viram Map, listas viram List, números viram
// Long ou Double). Basta para ler o dados_coletados.json sem bibliotecas.
public class Json {
    private final String s;
    private int i;

    private Json(String s) {
        this.s = s;
    }

    public static Object ler(String texto) {
        Json j = new Json(texto);
        j.espacos();
        Object v = j.valor();
        j.espacos();
        if (j.i != j.s.length()) throw j.erro("conteúdo depois do fim");
        return v;
    }

    private Object valor() {
        espacos();
        char c = s.charAt(i);
        switch (c) {
            case '{': return objeto();
            case '[': return lista();
            case '"': return texto();
            case 't': esperar("true"); return Boolean.TRUE;
            case 'f': esperar("false"); return Boolean.FALSE;
            case 'n': esperar("null"); return null;
            default: return numero();
        }
    }

    private Map<String, Object> objeto() {
        Map<String, Object> m = new LinkedHashMap<>();
        i++;
        espacos();
        if (s.charAt(i) == '}') { i++; return m; }
        while (true) {
            espacos();
            String chave = texto();
            espacos();
            if (s.charAt(i++) != ':') throw erro("esperava ':'");
            m.put(chave, valor());
            espacos();
            char c = s.charAt(i++);
            if (c == '}') return m;
            if (c != ',') throw erro("esperava ',' ou '}'");
        }
    }

    private List<Object> lista() {
        List<Object> l = new ArrayList<>();
        i++;
        espacos();
        if (s.charAt(i) == ']') { i++; return l; }
        while (true) {
            l.add(valor());
            espacos();
            char c = s.charAt(i++);
            if (c == ']') return l;
            if (c != ',') throw erro("esperava ',' ou ']'");
        }
    }

    private String texto() {
        if (s.charAt(i++) != '"') throw erro("esperava texto");
        StringBuilder sb = new StringBuilder();
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return sb.toString();
            if (c != '\\') { sb.append(c); continue; }
            char e = s.charAt(i++);
            switch (e) {
                case 'n': sb.append('\n'); break;
                case 't': sb.append('\t'); break;
                case 'r': sb.append('\r'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                default: sb.append(e);
            }
        }
    }

    private Object numero() {
        int inicio = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        String n = s.substring(inicio, i);
        if (n.isEmpty()) throw erro("valor inválido");
        if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
        return Long.parseLong(n);
    }

    private void esperar(String palavra) {
        if (!s.startsWith(palavra, i)) throw erro("esperava " + palavra);
        i += palavra.length();
    }

    private void espacos() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private RuntimeException erro(String msg) {
        return new IllegalArgumentException("JSON inválido na posição " + i + ": " + msg);
    }
}
