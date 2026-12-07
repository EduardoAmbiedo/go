import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

// Gera uma pasta de times atualizada a partir do dados_coletados.json (ESPN).
//
// Para cada liga coletada, casa os times da ESPN com os times do Brasfoot do
// mesmo país (pelo nome), troca os elencos e ajusta o nível dos times só o
// necessário para cada um cair na divisão certa num jogo novo (o jogo ordena os
// times de cada país pelo nível e reparte as divisões nessa ordem).
//
// A pasta "teams" original nunca é alterada: tudo é gravado em uma cópia.
//
// Uso: java -cp "classes;original.jar" Atualizar <dados_coletados.json> <pasta teams> <pasta de saída> <relatório>
//      [correspondencias.tsv]
public class Atualizar {
    static final String MARCA = ".gerado_pelo_atualizador";
    static final int ELENCO = 25;
    static final int[] COTA = {3, 8, 8, 6};          // goleiros, defensores, meias, atacantes
    static final int[] TITULARES = {1, 2, 2, 4, 2};  // por posição do Brasfoot (G, L, Z, M, A)

    static PrintWriter rel;
    static Map<Integer, String> nomesPaises = new HashMap<>();
    static Map<Integer, int[]> freqCaracteristicas = new HashMap<>(); // posição -> contagem por característica
    static Map<Integer, int[]> freqLado = new HashMap<>();           // posição -> [direito, esquerdo]

    // ------------------------------------------------------------------ times do Brasfoot

    static class TimeBf {
        File arquivo;
        e.t time;          // null se o arquivo estava ilegível
        String nome;
        int pais;
        int nivelOriginal;
        int nivel;
        boolean alterado;
        String origem;     // liga que atualizou o time
        int divisao;       // divisão real (0 = fora das ligas coletadas)
        boolean elencoAtualizado;
        boolean novo;          // clube criado pelo atualizador (não existia no Brasfoot)
        String escudoUrl;      // escudo a baixar para clubes novos
        String cor1, cor2;     // cores da camisa gerada para clubes novos
        // Faixa de nível que mantém o time na divisão nacional certa (preenchida
        // pelo ajuste das divisões; os estaduais só mexem dentro dela).
        int nivelMinimo = 1;
        int nivelMaximo = NIVEL_MAXIMO;
    }

    public static void main(String[] args) throws Exception {
        File json = new File(args[0]);
        File pastaTimes = new File(args[1]);
        File saida = new File(args[2]);
        File relatorio = new File(args[3]);
        File correspondencias = args.length > 4 ? new File(args[4]) : null;
        // Times escolhidos (uma linha "liga:id" por time). Sem o arquivo, todos os
        // times coletados têm o elenco atualizado; os não escolhidos continuam
        // contando para as divisões, mas mantêm o elenco do arquivo.
        Set<String> escolhidos = null;
        if (args.length > 5 && new File(args[5]).exists()) {
            escolhidos = new HashSet<>();
            for (String linha : Files.readAllLines(new File(args[5]).toPath(), StandardCharsets.UTF_8)) {
                linha = linha.replace("﻿", "").trim();
                if (!linha.isEmpty() && !linha.startsWith("#")) escolhidos.add(linha);
            }
        }

        new best.M(true);
        for (best.ac p : best.ac.values()) nomesPaises.put(Integer.parseInt(p.name().substring(1)), p.getNome());

        rel = new PrintWriter(relatorio, "UTF-8");
        Map<String, Object> dados = mapa(Json.ler(new String(Files.readAllBytes(json.toPath()), StandardCharsets.UTF_8)));
        rel.println("Atualização de times do Brasfoot - dados da ESPN coletados em " + dados.get("gerado_em"));
        rel.println();

        List<TimeBf> times = lerTimes(pastaTimes);
        Map<String, String> manuais = lerCorrespondencias(correspondencias);
        estatisticas(times);

        Map<Integer, TreeMap<Integer, List<TimeBf>>> divisoesPorPais = new HashMap<>();
        Map<Integer, TreeMap<Integer, List<TimeBf>>> estaduais = new TreeMap<>(); // estado -> divisão estadual -> participantes
        Set<TimeBf> usados = new HashSet<>();
        List<String> naoEncontrados = new ArrayList<>();
        List<String> aConferir = new ArrayList<>();
        int atualizados = 0;

        for (Object ol : lista(dados.get("ligas"))) {
            Map<String, Object> liga = mapa(ol);
            String codigo = (String) liga.get("codigo");
            int pais = inteiro(liga.get("pais"));
            int divisao = inteiro(liga.get("divisao"));
            Set<Integer> paisesLiga = new HashSet<>();
            paisesLiga.add(pais);
            for (Object p : lista(liga.get("paises_extras"))) paisesLiga.add(inteiro(p));
            // Estadual: só casa com times daquele estado, inclusive os que já vieram de uma liga nacional.
            Integer estado = liga.get("estadual") != null ? UFS.indexOf(liga.get("estadual")) : null;

            rel.println("== " + liga.get("nome") + " (" + codigo + ", " + nomesPaises.get(pais)
                + (estado != null ? ", estadual " + liga.get("estadual") : "") + ", divisão " + divisao + ")");
            List<Map<String, Object>> timesEspn = new ArrayList<>();
            for (Object ot : lista(liga.get("times"))) {
                // A ESPN lista times provisórios de mata-mata ("TBD Home", "TBD Away").
                if (!String.valueOf(mapa(ot).get("nome")).startsWith("TBD")) timesEspn.add(mapa(ot));
            }

            Map<Map<String, Object>, TimeBf> pares = casar(codigo, timesEspn, times, paisesLiga,
                estado != null ? new HashSet<>() : usados, manuais, estado);
            for (Map<String, Object> te : timesEspn) {
                TimeBf bf = pares.get(te);
                String nomeEspn = (String) te.get("nome");
                String chave = chaveFonte(codigo, te);
                int divisaoTime = te.get("divisao") != null ? inteiro(te.get("divisao")) : divisao;
                if (estado != null) estadoPorFonte.put(chave, estado);
                if (bf == null) {
                    boolean ignorado = "-".equals(manuais.get(codigo + ":" + te.get("id")));
                    rel.println("   NÃO ENCONTRADO  " + nomeEspn + "  (id " + codigo + ":" + te.get("id") + ")"
                        + (ignorado ? " - ignorado em correspondencias.tsv" : ""));
                    if (!ignorado) {
                        Pendente p = pendentes.computeIfAbsent(chave, k -> new Pendente(te, codigo));
                        p.vinculos.add(new int[]{pais, divisaoTime, estado == null ? -1 : estado});
                    }
                    continue;
                }
                casadosPorFonte.put(chave, bf);
                if (estado == null) usados.add(bf);
                List<Object> jogadores = lista(te.get("jogadores"));
                String detalhe;
                if (escolhidos != null && !escolhidos.contains(codigo + ":" + te.get("id"))) {
                    detalhe = "não escolhido; elenco mantido (conta só para a divisão)";
                } else if (jogadores.isEmpty()) {
                    detalhe = "sem elenco na fonte; só a divisão foi ajustada";
                } else if (bf.elencoAtualizado) {
                    detalhe = "elenco já atualizado por " + bf.origem;
                } else {
                    detalhe = atualizarElenco(bf, te, jogadores, pais);
                    bf.elencoAtualizado = true;
                    bf.origem = codigo;
                    atualizados++;
                }
                if (escolhidos == null || escolhidos.contains(codigo + ":" + te.get("id"))) {
                    String dadosClube = aplicarDadosClube(bf, te);
                    if (!dadosClube.isEmpty()) detalhe += "; " + dadosClube;
                }
                if (estado != null) {
                    // Um time listado em duas divisões do mesmo estadual fica na mais alta.
                    TreeMap<Integer, List<TimeBf>> doEstado = estaduais.computeIfAbsent(estado, k -> new TreeMap<>());
                    Integer jaEsta = null;
                    for (Map.Entry<Integer, List<TimeBf>> d : doEstado.entrySet()) if (d.getValue().contains(bf)) jaEsta = d.getKey();
                    if (jaEsta != null) {
                        detalhe = "já está na divisão estadual " + jaEsta;
                    } else {
                        doEstado.computeIfAbsent(divisao, k -> new ArrayList<>()).add(bf);
                    }
                    rel.println("   " + nomeEspn + "  ->  " + bf.arquivo.getName() + " (" + bf.nome + "): " + detalhe);
                    continue;
                }
                Double comum = coincidencias.get(te);
                Double nomeIgual = semelhancas.get(te);
                boolean conferir = !jogadores.isEmpty() && bf.time != null && comum != null && comum < 0.2
                    && nomeIgual != null && nomeIgual < 0.9;
                if (conferir) aConferir.add(codigo + ":" + te.get("id") + "\t" + nomeEspn + " -> " + bf.arquivo.getName() + " (" + bf.nome + ")");
                rel.println((conferir ? " ? " : "   ") + nomeEspn + "  ->  " + bf.arquivo.getName() + " (" + bf.nome + "): " + detalhe
                    + (comum != null && !jogadores.isEmpty() ? String.format(" [%.0f%% do elenco já no arquivo]", comum * 100) : ""));
                if (bf.pais == pais) {
                    // Um time pode ter divisão própria (ex.: eliminados na primeira fase da Série D).
                    bf.divisao = divisaoTime;
                    divisoesPorPais.computeIfAbsent(pais, k -> new TreeMap<>()).computeIfAbsent(divisaoTime, k -> new ArrayList<>()).add(bf);
                }
            }
            rel.println();
        }

        criarClubes(pastaTimes, times, divisoesPorPais, estaduais);
        naoEncontrados.addAll(naoCriados);

        rel.println("== Níveis ajustados para as divisões");
        for (Map.Entry<Integer, TreeMap<Integer, List<TimeBf>>> e : divisoesPorPais.entrySet()) {
            ajustarNiveis(e.getKey(), e.getValue(), times);
        }
        if (!estaduais.isEmpty()) ajustarEstaduais(estaduais, times);

        gravar(pastaTimes, saida, times);
        File pastaJogo = pastaTimes.getAbsoluteFile().getParentFile();
        verificar(new File(pastaJogo, "conf_ligas_nacionais"), divisoesPorPais, times);
        if (!estaduais.isEmpty()) verificarEstaduais(new File(pastaJogo, "conf_estadual"), estaduais, times);

        rel.println();
        rel.println("Resumo: " + atualizados + " elencos atualizados, " + naoEncontrados.size() + " times da ESPN sem correspondente no Brasfoot.");
        if (!aConferir.isEmpty()) {
            rel.println();
            rel.println("Casamentos para conferir (nome parecido mas não igual, e menos de 20% do elenco já estava no arquivo;");
            rel.println("marcados com ? acima).");
            rel.println("Se algum estiver errado, corrija em correspondencias.tsv:");
            for (String s : aConferir) rel.println("   " + s);
        }
        if (!naoEncontrados.isEmpty()) {
            rel.println("Para casar um time manualmente, acrescente em correspondencias.tsv uma linha:  <liga:id> <TAB> <arquivo.ban>");
            rel.println("(ou <liga:id> <TAB> - para ignorar o time). Times sem correspondente:");
            for (String s : naoEncontrados) rel.println("   " + s);
        }
        rel.close();
        System.out.println("Elencos atualizados: " + atualizados + "; times da ESPN sem correspondente: " + naoEncontrados.size());
        System.out.println("Pasta gerada: " + saida);
        System.out.println("Relatório: " + relatorio);
    }

    // ------------------------------------------------------------------ leitura

    static List<TimeBf> lerTimes(File pasta) throws Exception {
        List<TimeBf> times = new ArrayList<>();
        List<TimeBf> ilegiveis = new ArrayList<>();
        File[] arquivos = pasta.listFiles((d, n) -> n.endsWith(".ban"));
        Arrays.sort(arquivos);
        for (File f : arquivos) {
            TimeBf bf = new TimeBf();
            bf.arquivo = f;
            try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(f))) {
                bf.time = (e.t) in.readObject();
                bf.nome = bf.time.getNome();
                bf.pais = bf.time.getPais();
                bf.nivelOriginal = bf.nivel = bf.time.getNivel();
            } catch (IOException ex) {
                ilegiveis.add(bf);
            }
            times.add(bf);
        }
        // Arquivo ilegível: deduz nome e país pelo nome do arquivo (ex.: libertad_par.ban).
        for (TimeBf bf : ilegiveis) {
            String base = bf.arquivo.getName().replace(".ban", "");
            String sufixo = base.contains("_") ? base.substring(base.lastIndexOf('_')) : "";
            Map<Integer, Integer> contagem = new HashMap<>();
            for (TimeBf o : times) {
                if (o.time != null && o.arquivo.getName().endsWith(sufixo + ".ban")) contagem.merge(o.pais, 1, Integer::sum);
            }
            bf.pais = contagem.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(-1);
            bf.nome = base.contains("_") ? base.substring(0, base.lastIndexOf('_')) : base;
            bf.nivelOriginal = bf.nivel = 5;
            rel.println("Arquivo ilegível (zerado): " + bf.arquivo.getName() + " - será recriado se aparecer nos dados ("
                + nomesPaises.get(bf.pais) + ", nome provável '" + bf.nome + "').");
        }
        if (!ilegiveis.isEmpty()) rel.println();
        return times;
    }

    static Map<String, String> lerCorrespondencias(File f) throws IOException {
        Map<String, String> m = new HashMap<>();
        if (f == null || !f.exists()) return m;
        for (String linha : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
            linha = linha.replace("﻿", "");
            if (linha.startsWith("#") || !linha.contains("\t")) continue;
            String[] p = linha.split("\t");
            m.put(p[0].trim(), p[1].trim());
        }
        return m;
    }

    // Frequência de características e lado por posição nos times atuais, para
    // dar valores típicos aos jogadores novos.
    static void estatisticas(List<TimeBf> times) {
        for (TimeBf bf : times) {
            if (bf.time == null) continue;
            for (Object o : bf.time.getJogadores()) {
                e.g j = (e.g) o;
                int[] c = freqCaracteristicas.computeIfAbsent(j.getPosicao(), k -> new int[14]);
                if (j.getCr1() >= 0 && j.getCr1() < 14) c[j.getCr1()]++;
                if (j.getCr2() >= 0 && j.getCr2() < 14) c[j.getCr2()]++;
                int[] l = freqLado.computeIfAbsent(j.getPosicao(), k -> new int[2]);
                if (j.getLado() == 0 || j.getLado() == 1) l[j.getLado()]++;
            }
        }
    }

    // ------------------------------------------------------------------ casamento de times

    static final Set<String> PALAVRAS_VAZIAS = new HashSet<>(Arrays.asList(
        "fc", "cf", "sc", "ac", "afc", "cd", "ca", "club", "clube", "de", "da", "do", "das", "dos", "del", "la", "el",
        "the", "futebol", "football", "futbol", "fk", "sk", "if", "bk", "ff", "sv", "vfl", "vfb", "tsg", "ssc", "rcd",
        "ud", "sd", "cr", "ec", "se", "fbc", "calcio", "spor", "kulubu", "and", "e", "y", "s", "a", "d", "1", "jk"));

    static List<String> tokens(String nome) {
        String n = Normalizer.normalize(nome == null ? "" : nome, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase().replace("&", " and ").replaceAll("[^a-z0-9]+", " ").trim();
        List<String> t = new ArrayList<>();
        for (String p : n.split(" ")) if (!p.isEmpty() && !PALAVRAS_VAZIAS.contains(p)) t.add(p);
        return t;
    }

    static double semelhanca(String a, String b) {
        List<String> ta = tokens(a), tb = tokens(b);
        if (ta.isEmpty() || tb.isEmpty()) return 0;
        // Tokens equivalentes: iguais, um prefixo do outro (>= 3 letras) ou muito parecidos.
        // Palavra igual vale 1; prefixo ou grafia parecida vale 0,9, para que o nome
        // exato ganhe (ex.: "Chesterfield" casa com "Chesterfield", não com "Chester").
        double comuns = 0;
        List<String> resto = new ArrayList<>(tb);
        for (String x : ta) {
            int achado = -1;
            for (int k = 0; k < resto.size() && achado < 0; k++) if (x.equals(resto.get(k))) achado = k;
            if (achado >= 0) {
                comuns += 1;
                resto.remove(achado);
                continue;
            }
            for (int k = 0; k < resto.size(); k++) {
                String y = resto.get(k);
                boolean prefixo = (x.length() >= 3 && y.startsWith(x)) || (y.length() >= 3 && x.startsWith(y));
                if (prefixo || razao(x, y) >= 0.85) {
                    comuns += 0.9;
                    resto.remove(k);
                    break;
                }
            }
        }
        // Todas as palavras do nome mais curto aparecem no mais longo (ex.: "Grasshoppers" /
        // "Grasshopper Club Zurich") também conta, um pouco menos que nome igual.
        double porTokens = Math.max(comuns / Math.max(ta.size(), tb.size()),
            0.8 * comuns / Math.min(ta.size(), tb.size()));
        double porTexto = razao(String.join("", ta), String.join("", tb));
        return Math.max(porTokens, porTexto * 0.95);
    }

    // Siglas (até 4 letras, ex.: "ATL") só contam se forem iguais: por prefixo,
    // "ATL" pareceria com qualquer "Atl...".
    static double semelhancaCurta(String curto, String nome) {
        if (curto == null) return 0;
        if (curto.replaceAll("[^A-Za-z0-9]", "").length() > 4) return semelhanca(curto, nome);
        return tokens(nome).equals(tokens(curto)) ? 1 : 0;
    }

    static double razao(String a, String b) {
        int[] ant = new int[b.length() + 1], atual = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) ant[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            atual[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int custo = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                atual[j] = Math.min(Math.min(atual[j - 1] + 1, ant[j] + 1), ant[j - 1] + custo);
            }
            int[] t = ant; ant = atual; atual = t;
        }
        int maior = Math.max(a.length(), b.length());
        return maior == 0 ? 1 : 1 - ant[b.length()] / (double) maior;
    }

    static Map<Map<String, Object>, TimeBf> casar(String codigo, List<Map<String, Object>> timesEspn, List<TimeBf> times,
                                                    Set<Integer> paises, Set<TimeBf> usados, Map<String, String> manuais,
                                                    Integer estado) {
        Map<Map<String, Object>, TimeBf> pares = new HashMap<>();
        Set<TimeBf> ocupados = new HashSet<>(usados);
        List<Object[]> candidatos = new ArrayList<>(); // {timeEspn, timeBf, nota}
        for (Map<String, Object> te : timesEspn) {
            String chave = codigo + ":" + te.get("id");
            if (manuais.containsKey(chave)) {
                String arquivo = manuais.get(chave);
                if (arquivo.equals("-")) continue;
                for (TimeBf bf : times) {
                    if (bf.arquivo.getName().equalsIgnoreCase(arquivo)) {
                        pares.put(te, bf);
                        ocupados.add(bf);
                    }
                }
                continue;
            }
            int uf = estadoNoNome((String) te.get("nome"));
            // Com a UF conferida à parte, ela sai do nome comparado ("Atlético-BA" -> "Atlético").
            String nomeEspn = uf >= 0 ? ((String) te.get("nome")).trim().replaceAll("[- ][A-Z]{2}$", "") : (String) te.get("nome");
            for (TimeBf bf : times) {
                if (!paises.contains(bf.pais)) continue;
                if (estado != null && (bf.time == null || bf.time.getEstado() != estado)) continue;
                // Nome terminado em UF ("Atlético-BA"): só times desse estado, com bônus.
                if (uf >= 0 && bf.pais == BRASIL && bf.time != null && bf.time.getEstado() != uf) continue;
                String nomeBf = uf >= 0 ? bf.nome.trim().replaceAll("\\s*[- ]\\s*[A-Z]{2}$", "") : bf.nome;
                String curto = (String) te.get("nome_curto");
                double nome = Math.max(semelhanca(nomeEspn, nomeBf), semelhancaCurta(curto, nomeBf));
                // O nome do arquivo também é pista (ex.: "GAS" / gas_rr.ban = "GA Sampaio").
                nome = Math.max(nome, 0.9 * Math.max(semelhanca(nomeEspn, baseArquivo(bf)), semelhancaCurta(curto, baseArquivo(bf))));
                if (uf >= 0 && bf.pais == BRASIL) nome += 0.2;
                // Time principal nunca casa com time B/reserva (ex.: "Grasshoppers II").
                if (reserva(bf.nome) && !reserva((String) te.get("nome"))) continue;
                // Jogadores em comum desempatam nomes parecidos (ex.: "Sport" casa
                // com "Sport Recife", não com "FF Sports") e bastam sozinhos quando
                // metade do elenco é a mesma (ex.: "LAFC" / "Los Angeles FC").
                double comum = coincidencia(lista(te.get("jogadores")), bf);
                if (nome < 0.4 && comum < 0.5) continue;
                boolean aceito = nome >= 0.8 || comum >= 0.5 || (nome >= 0.6 && comum >= 0.1) || (nome >= 0.4 && comum >= 0.3)
                    || (nome >= 0.6 && (lista(te.get("jogadores")).isEmpty() || bf.time == null || bf.time.getJogadores().isEmpty()));
                if (aceito) candidatos.add(new Object[]{te, bf, nome + 2 * comum, comum, nome});
            }
        }
        // Atribuição gulosa pelos melhores pares, um para um.
        candidatos.sort((x, y) -> Double.compare((Double) y[2], (Double) x[2]));
        for (Object[] c : candidatos) {
            @SuppressWarnings("unchecked")
            Map<String, Object> te = (Map<String, Object>) c[0];
            TimeBf bf = (TimeBf) c[1];
            if (pares.containsKey(te) || ocupados.contains(bf)) continue;
            pares.put(te, bf);
            ocupados.add(bf);
            coincidencias.put(te, (Double) c[3]);
            semelhancas.put(te, (Double) c[4]);
        }
        return pares;
    }

    static final int BRASIL = 29;
    // Estados do Brasfoot, na ordem dos códigos (alfabética pela sigla).
    static final List<String> UFS = Arrays.asList("AC", "AL", "AM", "AP", "BA", "CE", "DF", "ES", "GO", "MA", "MG", "MS",
        "MT", "PA", "PB", "PE", "PI", "PR", "RJ", "RN", "RO", "RR", "RS", "SC", "SE", "SP", "TO");

    static int estadoNoNome(String nome) {
        if (nome == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[- ]([A-Z]{2})$").matcher(nome.trim());
        return m.find() ? UFS.indexOf(m.group(1)) : -1;
    }

    // Nome do arquivo sem o sufixo de país/estado (ex.: "gas_rr.ban" -> "gas").
    static String baseArquivo(TimeBf bf) {
        String base = bf.arquivo.getName().replace(".ban", "");
        return base.contains("_") ? base.substring(0, base.indexOf('_')) : base;
    }

    static Map<Map<String, Object>, Double> coincidencias = new HashMap<>();
    static Map<Map<String, Object>, Double> semelhancas = new HashMap<>();

    static final Set<String> MARCAS_RESERVA = new HashSet<>(Arrays.asList("ii", "b", "u19", "u20", "u21", "u23", "reserves", "reserve", "sub", "jong"));

    static boolean reserva(String nome) {
        for (String t : tokens(nome)) if (MARCAS_RESERVA.contains(t)) return true;
        return false;
    }

    // Fração dos jogadores do time da ESPN que já estão no arquivo do Brasfoot.
    static double coincidencia(List<Object> jogadoresEspn, TimeBf bf) {
        if (jogadoresEspn.isEmpty() || bf.time == null || bf.time.getJogadores().isEmpty()) return 0;
        List<e.g> antigos = new ArrayList<>();
        for (Object o : bf.time.getJogadores()) antigos.add((e.g) o);
        Set<e.g> aproveitados = new HashSet<>();
        int achados = 0;
        for (Object o : jogadoresEspn) {
            e.g a = jogadorAntigo(mapa(o), antigos, aproveitados);
            if (a != null) {
                aproveitados.add(a);
                achados++;
            }
        }
        return achados / (double) Math.min(jogadoresEspn.size(), antigos.size());
    }

    // ------------------------------------------------------------------ elencos

    static class Novo {
        Map<String, Object> espn;
        e.g antigo;          // jogador que já existia no arquivo, se houver
        int posicao;
        int camisa;
        int titularidade;    // peso das partidas na temporada: começou jogando vale 2, entrou do banco vale 1
    }

    static int numero(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    static String atualizarElenco(TimeBf bf, Map<String, Object> te, List<Object> jogadoresEspn, int paisLiga) throws Exception {
        if (bf.time == null) bf.time = recriarTime(bf, te);
        List<e.g> antigos = new ArrayList<>();
        for (Object o : bf.time.getJogadores()) antigos.add((e.g) o);

        // Casa cada jogador da ESPN com um jogador antigo pelo nome.
        List<Novo> todos = new ArrayList<>();
        Set<e.g> aproveitados = new HashSet<>();
        for (Object o : jogadoresEspn) {
            Map<String, Object> j = mapa(o);
            Novo n = new Novo();
            n.espn = j;
            n.antigo = jogadorAntigo(j, antigos, aproveitados);
            if (n.antigo != null) aproveitados.add(n.antigo);
            Object pos = j.get("posicao");
            n.posicao = pos == null ? 3 : inteiro(pos);
            n.camisa = j.get("camisa") == null ? 999 : inteiro(j.get("camisa"));
            int jogos = numero(j.get("jogos")), entradas = numero(j.get("entradas"));
            n.titularidade = 2 * Math.max(0, jogos - entradas) + entradas;
            todos.add(n);
        }
        int maiorTitularidade = 0;
        for (Novo n : todos) maiorTitularidade = Math.max(maiorTitularidade, n.titularidade);
        // Só usa as estatísticas se a temporada já tiver alguns jogos.
        boolean comEstatisticas = maiorTitularidade >= 6;

        // Escolhe o elenco: cotas por grupo de posição (G, D, M, A), com quem mais
        // jogou na temporada primeiro, depois quem já estava no time e pela camisa.
        Comparator<Novo> prioridade = Comparator.<Novo>comparingInt(n -> -n.titularidade)
            .thenComparingInt(n -> n.antigo != null ? 0 : 1).thenComparingInt(n -> n.camisa);
        List<Novo> elenco = new ArrayList<>();
        List<Novo> sobras = new ArrayList<>();
        for (int g = 0; g < 4; g++) {
            List<Novo> grupo = new ArrayList<>();
            for (Novo n : todos) if (grupoEspn(n.posicao) == g) grupo.add(n);
            grupo.sort(prioridade);
            for (int k = 0; k < grupo.size(); k++) (k < COTA[g] ? elenco : sobras).add(grupo.get(k));
        }
        sobras.sort(prioridade);
        for (Novo n : sobras) if (elenco.size() < ELENCO) elenco.add(n);

        // Defensores novos: separa laterais e zagueiros (~40% laterais).
        List<Novo> defensoresNovos = new ArrayList<>();
        int laterais = 0, defensores = 0;
        for (Novo n : elenco) {
            if (grupoEspn(n.posicao) != 1) continue;
            defensores++;
            if (n.antigo != null && (n.antigo.getPosicao() == 1 || n.antigo.getPosicao() == 2)) {
                if (n.antigo.getPosicao() == 1) laterais++;
            } else {
                defensoresNovos.add(n);
            }
        }
        int faltamLaterais = Math.max(0, Math.round(defensores * 0.4f) - laterais);
        defensoresNovos.sort(Comparator.comparingInt(n -> (n.camisa == 2 || n.camisa == 3) ? 0 : 1));
        Set<Novo> novosLaterais = new HashSet<>(defensoresNovos.subList(0, Math.min(faltamLaterais, defensoresNovos.size())));

        ArrayList<e.g> resultado = new ArrayList<>();
        Map<e.g, Integer> titularidade = new HashMap<>();
        int novos = 0, ladoLateral = 0;
        for (Novo n : elenco) {
            e.g j = new e.g();
            Map<String, Object> d = n.espn;
            j.setNome(nomeCurto((String) d.get("nome")));
            j.setIdade(Math.max(15, Math.min(45, inteiro(d.get("idade")))));
            j.setPais(d.get("pais") != null ? inteiro(d.get("pais")) : paisLiga);
            if (n.antigo != null) {
                e.g a = n.antigo;
                int posicao = grupoEspn(n.posicao) == 1 && (a.getPosicao() == 1 || a.getPosicao() == 2) ? a.getPosicao() : n.posicao;
                j.setPosicao(posicao);
                j.setLado(a.getLado());
                j.setCr1(a.getCr1());
                j.setCr2(a.getCr2());
                j.setHash(a.getHash());
                j.setEstrela(a.isEstrela());
                j.setTopMundial(a.isTopMundial());
                j.setStatus(a.getStatus());
            } else {
                novos++;
                int posicao = novosLaterais.contains(n) ? 1 : n.posicao;
                Random r = new Random(((String) d.get("nome")).hashCode() * 31L + bf.arquivo.getName().hashCode());
                j.setPosicao(posicao);
                j.setLado(posicao == 1 ? (ladoLateral++ % 2) : sortearLado(posicao, r));
                int[] cr = sortearCaracteristicas(posicao, r);
                j.setCr1(cr[0]);
                j.setCr2(cr[1]);
                // Qualidade de 3 a 9 pela participação na temporada (sem dados, o valor médio do jogo).
                j.setHash(comEstatisticas ? 3 + (int) Math.round(6.0 * n.titularidade / maiorTitularidade) : 6);
                j.setEstrela(false);
                j.setTopMundial(false);
                j.setStatus(0);
            }
            titularidade.put(j, n.titularidade);
            resultado.add(j);
        }
        if (comEstatisticas) {
            // Titulares: quem mais começou jogando na temporada, por posição.
            for (e.g j : resultado) j.setStatus(0);
            for (int pos = 0; pos < 5; pos++) {
                List<e.g> daPosicao = new ArrayList<>();
                for (e.g j : resultado) if (j.getPosicao() == pos && titularidade.get(j) > 0) daPosicao.add(j);
                daPosicao.sort(Comparator.comparingInt((e.g j) -> titularidade.get(j)).reversed());
                for (int k = 0; k < Math.min(TITULARES[pos], daPosicao.size()); k++) daPosicao.get(k).setStatus(1);
            }
        }
        definirTitulares(resultado);

        bf.time.setJogadores(resultado);
        bf.alterado = true;
        return resultado.size() + " jogadores (" + (resultado.size() - novos) + " já estavam no arquivo, " + novos + " novos"
            + (comEstatisticas ? "; titulares e força dos novos pelas partidas da temporada" : "") + ")";
    }

    static int grupoEspn(int posicaoBrasfoot) {
        switch (posicaoBrasfoot) {
            case 0: return 0;
            case 1: case 2: return 1;
            case 3: return 2;
            default: return 3;
        }
    }

    static e.g jogadorAntigo(Map<String, Object> j, List<e.g> antigos, Set<e.g> aproveitados) {
        List<String> nome = tokens((String) j.get("nome"));
        List<String> completo = tokens((String) j.get("nome_completo"));
        e.g achado = null;
        int achados = 0;
        for (e.g a : antigos) {
            if (aproveitados.contains(a)) continue;
            List<String> ta = tokens(a.getNome());
            if (ta.isEmpty()) continue;
            boolean igual = ta.equals(nome) || ta.equals(completo);
            // Apelido de uma palavra que aparece no nome completo (ex.: "Gabigol").
            boolean apelido = ta.size() == 1 && ta.get(0).length() >= 4 && (nome.contains(ta.get(0)) || completo.contains(ta.get(0)));
            // Mesmo sobrenome e mesma inicial (ex.: "B. White" / "Ben White").
            boolean sobrenome = ta.size() >= 2 && nome.size() >= 2
                && ta.get(ta.size() - 1).equals(nome.get(nome.size() - 1)) && ta.get(0).charAt(0) == nome.get(0).charAt(0);
            if (igual) return a;
            if (apelido || sobrenome) {
                achado = a;
                achados++;
            }
        }
        return achados == 1 ? achado : null;
    }

    static String nomeCurto(String nome) {
        if (nome == null) return "?";
        nome = nome.trim();
        if (nome.length() <= 22) return nome;
        String[] p = nome.split(" ");
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < p.length - 1; k++) sb.append(p[k].charAt(0)).append(". ");
        return sb.append(p[p.length - 1]).toString();
    }

    static int sortearLado(int posicao, Random r) {
        int[] l = freqLado.getOrDefault(posicao, new int[]{1, 0});
        return r.nextInt(l[0] + l[1] + 1) < l[1] ? 1 : 0;
    }

    static int[] sortearCaracteristicas(int posicao, Random r) {
        int[] f = freqCaracteristicas.getOrDefault(posicao, new int[14]).clone();
        int a = sortear(f, r);
        f[a] = 0;
        int b = sortear(f, r);
        return new int[]{a, b};
    }

    static int sortear(int[] pesos, Random r) {
        int total = 0;
        for (int p : pesos) total += p;
        if (total == 0) return 11;
        int x = r.nextInt(total);
        for (int k = 0; k < pesos.length; k++) {
            x -= pesos[k];
            if (x < 0) return k;
        }
        return pesos.length - 1;
    }

    // Garante um time titular completo (1 G, 2 L, 2 Z, 4 M, 2 A), sem mexer nos
    // titulares que vieram do arquivo antigo.
    static void definirTitulares(List<e.g> elenco) {
        int[] titulares = new int[5];
        for (e.g j : elenco) if (j.getStatus() == 1) titulares[j.getPosicao()]++;
        for (int pos = 0; pos < 5; pos++) {
            List<e.g> candidatos = new ArrayList<>();
            for (e.g j : elenco) if (j.getPosicao() == pos && j.getStatus() == 0) candidatos.add(j);
            candidatos.sort(Comparator.comparingInt(e.g::getHash).reversed());
            for (e.g j : candidatos) {
                if (titulares[pos] >= TITULARES[pos]) break;
                j.setStatus(1);
                titulares[pos]++;
            }
        }
    }

    static e.t recriarTime(TimeBf bf, Map<String, Object> te) throws Exception {
        e.t t = new e.t();
        campo(t, "valid", true);
        campo(t, "a", bf.pais);
        campo(t, "b", 0);
        campo(t, "c", bf.nivel);
        campo(t, "d", bf.arquivo.getName().replace(".ban", ""));
        campo(t, "e", te.get("nome"));
        campo(t, "f", "Estádio " + te.get("nome_curto"));
        campo(t, "g", 10000);
        campo(t, "h", "");
        campo(t, "i", bf.pais);
        campo(t, "n", 1);
        campo(t, "cor1", te.get("cor1") != null ? te.get("cor1") : "#FFFFFF");
        campo(t, "cor2", te.get("cor2") != null ? te.get("cor2") : "#000000");
        bf.nome = (String) te.get("nome");
        rel.println("   (arquivo " + bf.arquivo.getName() + " estava ilegível e foi recriado)");
        return t;
    }

    static void campo(Object o, String nome, Object valor) throws Exception {
        Field f = o.getClass().getDeclaredField(nome);
        f.setAccessible(true);
        f.set(o, valor);
    }

    // ------------------------------------------------------------------ dados dos clubes

    // Nome do estádio e cores do uniforme reais (ESPN). A capacidade não vem na fonte.
    static String aplicarDadosClube(TimeBf bf, Map<String, Object> te) throws Exception {
        if (bf.time == null) return "";
        List<String> mudou = new ArrayList<>();
        String estadio = (String) te.get("estadio");
        if (estadio != null && !estadio.equals(bf.time.getEstadio())) {
            bf.time.setEstadio(estadio);
            mudou.add("estádio");
        }
        String cor1 = (String) te.get("cor1"), cor2 = (String) te.get("cor2");
        if (cor1 != null && !cor1.equalsIgnoreCase(bf.time.getCor1())) {
            campo(bf.time, "cor1", cor1);
            if (cor2 != null) campo(bf.time, "cor2", cor2);
            mudou.add("cores");
        }
        if (mudou.isEmpty()) return "";
        bf.alterado = true;
        return "dados do clube: " + String.join(", ", mudou);
    }

    // ------------------------------------------------------------------ clubes novos

    // Time da fonte sem correspondente no Brasfoot, com as divisões em que joga
    // (país, divisão, estado ou -1).
    static class Pendente {
        final Map<String, Object> te;
        final String codigo;
        final List<int[]> vinculos = new ArrayList<>();

        Pendente(Map<String, Object> te, String codigo) {
            this.te = te;
            this.codigo = codigo;
        }
    }

    static final Map<String, Pendente> pendentes = new LinkedHashMap<>();
    static final Map<String, TimeBf> casadosPorFonte = new HashMap<>();
    static final Map<String, Integer> estadoPorFonte = new HashMap<>();
    static final List<String> naoCriados = new ArrayList<>();

    // O mesmo clube tem o mesmo id em todas as ligas da mesma fonte.
    static String chaveFonte(String codigo, Map<String, Object> te) {
        return (codigo.startsWith("ge.") ? "ge:" : "espn:") + te.get("id");
    }

    static void criarClubes(File pastaTimes, List<TimeBf> times, Map<Integer, TreeMap<Integer, List<TimeBf>>> divisoesPorPais,
                            Map<Integer, TreeMap<Integer, List<TimeBf>>> estaduais) throws Exception {
        rel.println("== Clubes que não existiam no Brasfoot");
        colherNomes(times);
        Set<String> arquivos = new HashSet<>();
        for (TimeBf t : times) arquivos.add(t.arquivo.getName().toLowerCase());
        int criados = 0;
        for (Map.Entry<String, Pendente> e : pendentes.entrySet()) {
            Pendente p = e.getValue();
            String nome = (String) p.te.get("nome");
            String id = p.codigo + ":" + p.te.get("id");

            // Casou em outra liga (ex.: na Série D com outro nome): usa o mesmo time.
            TimeBf existente = casadosPorFonte.get(e.getKey());
            if (existente != null) {
                for (int[] v : p.vinculos) vincular(existente, v, divisoesPorPais, estaduais);
                rel.println("   " + nome + ": é o " + existente.nome + " (casado em outra liga)");
                continue;
            }

            int pais = p.vinculos.get(0)[0];
            Integer estado = null;
            if (pais == BRASIL) {
                for (int[] v : p.vinculos) if (v[2] >= 0) estado = v[2];
                if (estado == null) estado = estadoPorFonte.get(e.getKey());
                if (estado == null && estadoNoNome(nome) >= 0) estado = estadoNoNome(nome);
                if (estado == null) {
                    naoCriados.add(id + "\t" + nome);
                    rel.println("   " + nome + ": não criado (estado desconhecido)");
                    continue;
                }
            }

            // Nome parecido com um time existente: provavelmente é ele com outro nome.
            String nomeComparado = estadoNoNome(nome) >= 0 ? nome.trim().replaceAll("[- ][A-Z]{2}$", "") : nome;
            TimeBf parecido = null;
            double melhor = 0;
            for (TimeBf t : times) {
                if (t.pais != pais || t.time == null || (estado != null && t.time.getEstado() != estado)) continue;
                double s = duplicata(nomeComparado, t.nome);
                if (s > melhor) {
                    melhor = s;
                    parecido = t;
                }
            }
            if (melhor >= 0.7) {
                naoCriados.add(id + "\t" + nome);
                rel.println("   " + nome + ": não criado, pode ser o " + parecido.nome + " (" + parecido.arquivo.getName()
                    + "); se for, case em correspondencias.tsv");
                continue;
            }

            int alvo = nivelDoGrupo(p.vinculos.get(0), divisoesPorPais, estaduais);
            TimeBf modelo = escolherModelo(times, pais, estado, alvo);
            if (modelo == null) {
                naoCriados.add(id + "\t" + nome);
                rel.println("   " + nome + ": não criado (nenhum time do país para servir de modelo)");
                continue;
            }

            e.t t = clonar(modelo.time);
            String ref = nomeArquivo(nome, modelo.arquivo.getName(), arquivos);
            String estadio = (String) p.te.get("estadio");
            t.setNome(nome);
            t.setFileRef(ref);
            t.setEstadio(estadio != null ? estadio : "Estádio " + nome);
            t.setNivel(alvo);
            if (estado != null) t.setEstado(estado);
            t.setJogadores(new ArrayList());
            t.setJuniores(new ArrayList());
            String cor1 = (String) p.te.get("cor1"), cor2 = (String) p.te.get("cor2");
            if (cor1 != null) campo(t, "cor1", cor1);
            if (cor2 != null) campo(t, "cor2", cor2);

            TimeBf bf = new TimeBf();
            bf.arquivo = new File(pastaTimes, ref + ".ban");
            bf.time = t;
            bf.nome = nome;
            bf.pais = pais;
            bf.nivel = bf.nivelOriginal = alvo;
            bf.alterado = true;
            bf.novo = true;
            bf.escudoUrl = (String) p.te.get("escudo");
            bf.cor1 = cor1 != null ? cor1 : t.getCor1();
            bf.cor2 = cor2 != null ? cor2 : t.getCor2();
            List<Object> jogadores = lista(p.te.get("jogadores"));
            String elenco = jogadores.isEmpty() ? gerarElenco(bf, pais) : atualizarElenco(bf, p.te, jogadores, pais);
            bf.elencoAtualizado = true;
            bf.origem = p.codigo;
            times.add(bf);
            casadosPorFonte.put(e.getKey(), bf);
            for (int[] v : p.vinculos) vincular(bf, v, divisoesPorPais, estaduais);
            criados++;
            rel.println("   CRIADO  " + nome + " -> " + ref + ".ban (" + nomesPaises.get(pais)
                + (estado != null ? "-" + UFS.get(estado) : "") + ", nível " + alvo + ", modelo " + modelo.nome + "): " + elenco
                + (bf.escudoUrl != null ? "; escudo da ESPN" : "; escudo padrão do jogo"));
        }
        rel.println("   " + criados + " clubes criados, " + naoCriados.size() + " não criados.");
        rel.println();
        System.out.println("Clubes criados: " + criados + "; não criados: " + naoCriados.size());
    }

    // Semelhança para decidir se um clube "novo" já existe com outro nome. Mais
    // rígida que a do casamento: palavras em comum contam sobre o nome mais longo
    // (sem o bônus de "contido no outro"), para "Boston United" não parecer
    // "Sutton United" nem "Rodina Moscow" parecer "Dinamo Moscow"; e time B nunca
    // é o mesmo que o principal ("Jong Ajax" / "Ajax").
    static double duplicata(String a, String b) {
        if (reserva(a) != reserva(b)) return 0;
        List<String> ta = tokens(a), tb = tokens(b);
        if (ta.isEmpty() || tb.isEmpty()) return 0;
        int comuns = 0;
        List<String> resto = new ArrayList<>(tb);
        for (String x : ta) {
            for (int k = 0; k < resto.size(); k++) {
                if (x.equals(resto.get(k)) || razao(x, resto.get(k)) >= 0.85) {
                    comuns++;
                    resto.remove(k);
                    break;
                }
            }
        }
        double porPalavras = comuns / (double) Math.max(ta.size(), tb.size());
        double porTexto = razao(String.join("", ta), String.join("", tb));
        return Math.max(porPalavras, porTexto >= 0.85 ? porTexto : 0);
    }

    static void vincular(TimeBf bf, int[] v, Map<Integer, TreeMap<Integer, List<TimeBf>>> divisoesPorPais,
                         Map<Integer, TreeMap<Integer, List<TimeBf>>> estaduais) {
        if (v[2] >= 0) {
            TreeMap<Integer, List<TimeBf>> doEstado = estaduais.computeIfAbsent(v[2], k -> new TreeMap<>());
            for (List<TimeBf> l : doEstado.values()) if (l.contains(bf)) return;
            doEstado.computeIfAbsent(v[1], k -> new ArrayList<>()).add(bf);
        } else if (bf.pais == v[0]) {
            TreeMap<Integer, List<TimeBf>> doPais = divisoesPorPais.computeIfAbsent(v[0], k -> new TreeMap<>());
            for (List<TimeBf> l : doPais.values()) if (l.contains(bf)) return;
            bf.divisao = v[1];
            doPais.computeIfAbsent(v[1], k -> new ArrayList<>()).add(bf);
        }
    }

    // Nível mediano dos times que já estão na mesma divisão (o ajuste das divisões refina depois).
    static int nivelDoGrupo(int[] v, Map<Integer, TreeMap<Integer, List<TimeBf>>> divisoesPorPais,
                            Map<Integer, TreeMap<Integer, List<TimeBf>>> estaduais) {
        TreeMap<Integer, List<TimeBf>> grupos = v[2] >= 0 ? estaduais.get(v[2]) : divisoesPorPais.get(v[0]);
        List<TimeBf> grupo = grupos == null ? null : grupos.get(v[1]);
        if (grupo == null || grupo.isEmpty()) return 5;
        int[] niveis = grupo.stream().mapToInt(t -> t.nivel).sorted().toArray();
        return niveis[niveis.length / 2];
    }

    static TimeBf escolherModelo(List<TimeBf> times, int pais, Integer estado, int alvo) {
        TimeBf melhor = null;
        for (int tentativa = 0; tentativa < 2 && melhor == null; tentativa++) {
            for (TimeBf t : times) {
                if (t.time == null || t.novo || t.pais != pais) continue;
                if (tentativa == 0 && estado != null && t.time.getEstado() != estado) continue;
                if (melhor == null || Math.abs(t.nivel - alvo) < Math.abs(melhor.nivel - alvo)) melhor = t;
            }
        }
        return melhor;
    }

    static e.t clonar(e.t original) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        try (ObjectInputStream in = new ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
            return (e.t) in.readObject();
        }
    }

    // Nome do arquivo no padrão do jogo: nome sem acentos + sufixo do país do modelo (ex.: kilmarnock_esc).
    static String nomeArquivo(String nome, String arquivoModelo, Set<String> usados) {
        String base = Normalizer.normalize(nome, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase().replaceAll("[^a-z0-9]", "");
        if (base.isEmpty()) base = "clube";
        String modelo = arquivoModelo.replace(".ban", "");
        String sufixo = modelo.contains("_") ? modelo.substring(modelo.lastIndexOf('_')) : "";
        String ref = base + sufixo;
        for (int n = 2; usados.contains((ref + ".ban").toLowerCase()); n++) ref = base + n + sufixo;
        usados.add((ref + ".ban").toLowerCase());
        return ref;
    }

    // Elenco para clube novo sem elenco na fonte: 22 jogadores com nomes do gerador do jogo.
    static String gerarElenco(TimeBf bf, int pais) {
        int[] posicoes = {0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 4, 4, 4, 4, 4};
        Random r = new Random(bf.nome.hashCode());
        ArrayList<e.g> elenco = new ArrayList<>();
        Set<String> nomes = new HashSet<>();
        int lateral = 0;
        for (int posicao : posicoes) {
            e.g j = new e.g();
            String nome = nomeAleatorio(pais, r);
            for (int k = 0; k < 10 && nomes.contains(nome); k++) nome = nomeAleatorio(pais, r);
            nomes.add(nome);
            j.setNome(nome);
            j.setIdade(18 + r.nextInt(16));
            j.setPais(pais);
            j.setPosicao(posicao);
            j.setLado(posicao == 1 ? (lateral++ % 2) : sortearLado(posicao, r));
            int[] cr = sortearCaracteristicas(posicao, r);
            j.setCr1(cr[0]);
            j.setCr2(cr[1]);
            j.setHash(3 + r.nextInt(5));
            j.setEstrela(false);
            j.setTopMundial(false);
            j.setStatus(0);
            elenco.add(j);
        }
        definirTitulares(elenco);
        bf.time.setJogadores(elenco);
        return elenco.size() + " jogadores gerados (a fonte não tem elenco)";
    }

    // Primeiros nomes e sobrenomes dos jogadores do país nos arquivos do Brasfoot.
    static final Map<Integer, List<String>> primeirosNomes = new HashMap<>();
    static final Map<Integer, List<String>> sobrenomes = new HashMap<>();
    static final Map<Integer, List<String>> apelidos = new HashMap<>();

    static void colherNomes(List<TimeBf> times) {
        for (TimeBf t : times) {
            if (t.time == null || t.novo) continue;
            for (Object o : t.time.getJogadores()) {
                e.g j = (e.g) o;
                String[] partes = j.getNome().trim().split("\\s+");
                if (partes.length == 1) {
                    apelidos.computeIfAbsent(j.getPais(), k -> new ArrayList<>()).add(partes[0]);
                } else {
                    primeirosNomes.computeIfAbsent(j.getPais(), k -> new ArrayList<>()).add(partes[0]);
                    sobrenomes.computeIfAbsent(j.getPais(), k -> new ArrayList<>()).add(partes[partes.length - 1]);
                }
            }
        }
    }

    // Nome no estilo do país: primeiro nome de um jogador e sobrenome de outro
    // (no Brasil, às vezes só um apelido, como é comum lá).
    static String nomeAleatorio(int pais, Random r) {
        if (primeirosNomes.isEmpty()) return "Jogador " + (r.nextInt(900) + 100);
        List<String> primeiros = primeirosNomes.getOrDefault(pais, primeirosNomes.get(BRASIL));
        List<String> ultimos = sobrenomes.getOrDefault(pais, sobrenomes.get(BRASIL));
        List<String> unicos = apelidos.get(pais);
        if (unicos != null && unicos.size() > 20 && r.nextInt(100) < 25) return unicos.get(r.nextInt(unicos.size()));
        return primeiros.get(r.nextInt(primeiros.size())) + " " + ultimos.get(r.nextInt(ultimos.size()));
    }

    // ------------------------------------------------------------------ imagens de clubes novos

    static void gravarImagens(File destino, TimeBf bf) {
        String ref = bf.arquivo.getName().replace(".ban", "");
        try {
            java.awt.image.BufferedImage camisa = desenharCamisa(cor(bf.cor1, java.awt.Color.WHITE), cor(bf.cor2, java.awt.Color.BLACK));
            javax.imageio.ImageIO.write(camisa, "png", new File(destino, "camisas/" + ref + ".png"));
        } catch (Exception ex) {
            rel.println("(camisa de " + bf.nome + " não gerada: " + ex.getMessage() + ")");
        }
        if (bf.escudoUrl == null) return;
        try {
            java.net.URLConnection c = new java.net.URL(bf.escudoUrl).openConnection();
            c.setRequestProperty("User-Agent", "Mozilla/5.0");
            c.setConnectTimeout(20000);
            c.setReadTimeout(20000);
            java.awt.image.BufferedImage escudo;
            try (java.io.InputStream in = c.getInputStream()) {
                escudo = javax.imageio.ImageIO.read(in);
            }
            if (escudo == null) return;
            javax.imageio.ImageIO.write(reduzir(escudo, 60), "png", new File(destino, "escudos/" + ref + ".png"));
            javax.imageio.ImageIO.write(reduzir(escudo, 18), "png", new File(destino, "escudosMini/" + ref + ".png"));
        } catch (Exception ex) {
            rel.println("(escudo de " + bf.nome + " não baixado: " + ex.getMessage() + ")");
        }
    }

    static java.awt.Color cor(String hex, java.awt.Color padrao) {
        try {
            return java.awt.Color.decode(hex);
        } catch (Exception e) {
            return padrao;
        }
    }

    // Reduz em etapas (metade por vez) para o escudo pequeno não ficar serrilhado.
    static java.awt.image.BufferedImage reduzir(java.awt.image.BufferedImage img, int lado) {
        java.awt.image.BufferedImage atual = img;
        int w = img.getWidth(), h = img.getHeight();
        while (true) {
            w = Math.max(lado, w / 2);
            h = Math.max(lado, h / 2);
            java.awt.image.BufferedImage prox = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = prox.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(atual, 0, 0, w, h, null);
            g.dispose();
            atual = prox;
            if (w == lado && h == lado) return atual;
        }
    }

    // Camisa 55x55 simples: corpo na cor principal, mangas e gola na secundária.
    static java.awt.image.BufferedImage desenharCamisa(java.awt.Color principal, java.awt.Color secundaria) {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(55, 55, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        java.awt.Polygon corpo = new java.awt.Polygon(new int[]{20, 13, 14, 14, 41, 41, 42, 35, 27}, new int[]{6, 9, 22, 50, 50, 22, 9, 6, 12}, 9);
        java.awt.Polygon mangaE = new java.awt.Polygon(new int[]{13, 3, 8, 14}, new int[]{9, 20, 27, 22}, 4);
        java.awt.Polygon mangaD = new java.awt.Polygon(new int[]{42, 52, 47, 41}, new int[]{9, 20, 27, 22}, 4);
        g.setColor(principal);
        g.fill(corpo);
        g.setColor(secundaria);
        g.fill(mangaE);
        g.fill(mangaD);
        g.setStroke(new java.awt.BasicStroke(2.2f));
        g.drawPolyline(new int[]{20, 27, 35}, new int[]{6, 12, 6}, 3);
        java.awt.Color contorno = principal.darker().darker();
        g.setColor(contorno);
        g.setStroke(new java.awt.BasicStroke(1f));
        g.draw(corpo);
        g.draw(mangaE);
        g.draw(mangaD);
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ níveis por divisão

    // O jogo ordena os times de cada país pelo nível (maior primeiro) e reparte as
    // divisões nessa ordem. Entre cada divisão e a de baixo (e entre a última
    // divisão coletada e os demais times do país) escolhe-se a linha de corte que
    // exige menos mudança no total: os times de cima ficam acima dela e os de
    // baixo, no máximo nela.
    static final int NIVEL_MAXIMO = 25;

    static void ajustarNiveis(int pais, TreeMap<Integer, List<TimeBf>> divisoes, List<TimeBf> todos) {
        rel.println("   " + nomesPaises.get(pais) + ":");
        List<List<TimeBf>> grupos = new ArrayList<>(divisoes.values());
        List<String> rotulos = new ArrayList<>();
        for (Integer d : divisoes.keySet()) rotulos.add("divisão " + d);
        Set<TimeBf> nasDivisoes = new HashSet<>();
        for (List<TimeBf> g : grupos) nasDivisoes.addAll(g);
        List<TimeBf> resto = new ArrayList<>();
        for (TimeBf t : todos) if (t.pais == pais && !nasDivisoes.contains(t) && t.time != null) resto.add(t);
        if (!resto.isEmpty()) {
            grupos.add(resto);
            rotulos.add("demais times");
        }

        int tetoDeCima = NIVEL_MAXIMO;      // nível máximo permitido ao grupo atual
        for (int k = 0; k + 1 < grupos.size(); k++) {
            List<TimeBf> cima = grupos.get(k), baixo = grupos.get(k + 1);
            for (TimeBf t : cima) t.nivel = Math.min(t.nivel, tetoDeCima);
            int melhorCorte = 1;
            long menorCusto = Long.MAX_VALUE;
            for (int corte = 1; corte < tetoDeCima; corte++) {
                long custo = 0;
                for (TimeBf t : cima) custo += Math.max(0, corte + 1 - t.nivel);
                for (TimeBf t : baixo) custo += Math.max(0, t.nivel - corte);
                if (custo < menorCusto) {
                    menorCusto = custo;
                    melhorCorte = corte;
                }
            }
            for (TimeBf t : cima) {
                t.nivel = Math.max(t.nivel, melhorCorte + 1);
                t.nivelMinimo = melhorCorte + 1;
                t.nivelMaximo = tetoDeCima;
            }
            tetoDeCima = melhorCorte;
        }
        for (TimeBf t : grupos.get(grupos.size() - 1)) {
            t.nivel = Math.min(t.nivel, tetoDeCima);
            t.nivelMinimo = 1;
            t.nivelMaximo = tetoDeCima;
        }
        for (int k = 0; k < grupos.size(); k++) relatarMudancas(rotulos.get(k), grupos.get(k));
    }

    // Estaduais: o jogo ordena os times do estado pelo nível e reparte as
    // divisões estaduais nessa ordem (A1, A2, ...). Entre cada divisão e as de
    // baixo escolhe-se a linha de corte que muda menos, sem sair da faixa que
    // mantém cada time na sua divisão nacional. O que não couber nessa faixa vai
    // para o relatório como conflito.
    static void ajustarEstaduais(Map<Integer, TreeMap<Integer, List<TimeBf>>> estaduais, List<TimeBf> todos) {
        rel.println();
        rel.println("== Níveis ajustados para os estaduais");
        for (Map.Entry<Integer, TreeMap<Integer, List<TimeBf>>> e : estaduais.entrySet()) {
            int estado = e.getKey();
            List<List<TimeBf>> grupos = new ArrayList<>(e.getValue().values());
            Set<TimeBf> participantes = new HashSet<>();
            for (List<TimeBf> g : grupos) participantes.addAll(g);
            List<TimeBf> outros = new ArrayList<>();
            for (TimeBf t : todos) {
                if (t.pais == BRASIL && t.time != null && t.time.getEstado() == estado && !participantes.contains(t)) outros.add(t);
            }
            grupos.add(outros);
            Map<TimeBf, Integer> antes = new HashMap<>();
            for (List<TimeBf> g : grupos) for (TimeBf t : g) antes.put(t, t.nivel);

            List<String> conflitos = new ArrayList<>();
            int teto = NIVEL_MAXIMO;
            for (int k = 0; k + 1 < grupos.size(); k++) {
                List<TimeBf> cima = grupos.get(k);
                List<TimeBf> baixo = new ArrayList<>();
                for (int j = k + 1; j < grupos.size(); j++) baixo.addAll(grupos.get(j));
                int melhorCorte = 0;
                long melhorCusto = Long.MAX_VALUE;
                for (int corte = 0; corte < teto; corte++) {
                    long nConflitos = 0, custo = 0;
                    for (TimeBf t : cima) {
                        if (t.nivelMaximo < corte + 1) nConflitos++;
                        custo += Math.max(0, Math.min(corte + 1, t.nivelMaximo) - t.nivel);
                    }
                    for (TimeBf t : baixo) {
                        if (t.nivelMinimo > corte) nConflitos++;
                        custo += Math.max(0, t.nivel - Math.max(corte, t.nivelMinimo));
                    }
                    long total = nConflitos * 100000 + custo;
                    if (total < melhorCusto) {
                        melhorCusto = total;
                        melhorCorte = corte;
                    }
                }
                String rotulo = "divisão estadual " + (k + 1);
                for (TimeBf t : cima) {
                    t.nivel = Math.max(t.nivel, Math.min(melhorCorte + 1, t.nivelMaximo));
                    if (t.nivelMaximo < melhorCorte + 1) {
                        conflitos.add(t.nome + " (" + rotulo + ", mas a divisão nacional limita o nível a " + t.nivelMaximo + ")");
                    }
                }
                for (TimeBf t : baixo) {
                    t.nivel = Math.min(t.nivel, Math.max(melhorCorte, t.nivelMinimo));
                    if (t.nivelMinimo > melhorCorte) {
                        conflitos.add(t.nome + " (abaixo da " + rotulo + ", mas a divisão nacional exige nível " + t.nivelMinimo + "+)");
                    }
                }
                teto = Math.max(1, melhorCorte);
            }
            List<String> mudancas = new ArrayList<>();
            for (Map.Entry<TimeBf, Integer> a : antes.entrySet()) {
                TimeBf t = a.getKey();
                if (t.nivel != a.getValue()) {
                    mudancas.add(t.nome + " " + a.getValue() + "->" + t.nivel);
                    t.alterado = true;
                }
            }
            StringBuilder tam = new StringBuilder();
            for (Map.Entry<Integer, List<TimeBf>> d : e.getValue().entrySet()) tam.append(d.getValue().size()).append(' ');
            rel.println("   " + UFS.get(estado) + " (participantes por divisão: " + tam.toString().trim() + "; " + outros.size()
                + " outros times): " + (mudancas.isEmpty() ? "sem mudanças" : String.join(", ", mudancas)));
            if (!conflitos.isEmpty()) rel.println("      conflitos: " + String.join("; ", conflitos));
        }
    }

    // Simula as divisões de cada estadual num jogo novo: vagas pelo conf_estadual (.ces).
    static void verificarEstaduais(File pastaConf, Map<Integer, TreeMap<Integer, List<TimeBf>>> estaduais, List<TimeBf> times) {
        Map<String, Integer> vagas = new HashMap<>(); // "estado:divisão" -> vagas
        File[] arquivos = pastaConf.listFiles((d, n) -> n.endsWith(".ces"));
        if (arquivos != null) {
            for (File f : arquivos) {
                try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(f))) {
                    Object o = in.readObject();
                    for (Field campo : o.getClass().getDeclaredFields()) {
                        campo.setAccessible(true);
                        if (!(campo.get(o) instanceof List)) continue;
                        for (Object c : (List<?>) campo.get(o)) {
                            est.ConfigEstadualType cfg = (est.ConfigEstadualType) c;
                            vagas.put(cfg.getId() + ":" + cfg.getDivisao(), best.aq.sL[cfg.getFormula()][0]);
                        }
                    }
                } catch (Exception ex) {
                    rel.println("(não consegui ler " + f.getName() + ")");
                }
            }
        }
        rel.println();
        rel.println("== Verificação: divisões dos estaduais num jogo novo");
        int certos = 0, semVaga = 0, errados = 0;
        for (Map.Entry<Integer, TreeMap<Integer, List<TimeBf>>> e : estaduais.entrySet()) {
            int estado = e.getKey();
            List<TimeBf> doEstado = new ArrayList<>();
            for (TimeBf t : times) if (t.pais == BRASIL && t.time != null && t.time.getEstado() == estado) doEstado.add(t);
            doEstado.sort(Comparator.comparingInt((TimeBf t) -> t.nivel).reversed());
            // Divisão de cada time no jogo: o jogo reparte até 4 divisões na ordem do nível.
            Map<TimeBf, Integer> noJogo = new HashMap<>();
            int pos = 0;
            for (int d = 1; d <= 4 && pos < doEstado.size(); d++) {
                int n = vagas.getOrDefault(estado + ":" + d, 6);
                for (int k = 0; k < n && pos < doEstado.size(); k++) noJogo.put(doEstado.get(pos++), d);
            }
            List<String> partes = new ArrayList<>();
            for (Map.Entry<Integer, List<TimeBf>> d : e.getValue().entrySet()) {
                int div = d.getKey();
                int n = vagas.getOrDefault(estado + ":" + div, 6);
                List<String> fora = new ArrayList<>();
                int dentro = 0;
                for (TimeBf t : d.getValue()) if (Integer.valueOf(div).equals(noJogo.get(t))) dentro++; else fora.add(t.nome + " (" + (noJogo.get(t) == null ? "sem divisão" : "div. " + noJogo.get(t)) + ")");
                certos += dentro;
                int excedente = Math.max(0, d.getValue().size() - n);
                semVaga += Math.min(excedente, fora.size());
                errados += Math.max(0, fora.size() - excedente);
                partes.add("div. " + div + ": " + dentro + "/" + d.getValue().size() + " (" + n + " vagas)"
                    + (fora.isEmpty() ? "" : "; fora: " + String.join(", ", fora)));
            }
            rel.println("   " + UFS.get(estado) + " - " + String.join(" | ", partes));
        }
        rel.println("   Total: " + certos + " times na divisão estadual certa, " + semVaga + " sem vaga (divisão real maior que a do jogo), "
            + errados + " fora (conflito com a divisão nacional ou vagas tomadas por quem sobrou de cima).");
        System.out.println("Verificação dos estaduais: " + certos + " na divisão certa, " + semVaga + " sem vaga, " + errados + " fora");
    }

    static void relatarMudancas(String rotulo, List<TimeBf> grupo) {
        List<String> mudancas = new ArrayList<>();
        for (TimeBf t : grupo) {
            if (t.nivel != t.nivelOriginal) {
                mudancas.add(t.nome + " " + t.nivelOriginal + "->" + t.nivel);
                t.alterado = true;
            }
        }
        rel.println("      " + rotulo + " (" + grupo.size() + " times): " + (mudancas.isEmpty() ? "sem mudanças" : String.join(", ", mudancas)));
    }

    // ------------------------------------------------------------------ verificação

    // Simula como o jogo monta as divisões num jogo novo: lê quantos times cada
    // divisão tem (conf_ligas_nacionais), ordena os times do país pelo nível e
    // reparte. Compara com a divisão real de cada time coletado.
    static void verificar(File pastaConf, Map<Integer, TreeMap<Integer, List<TimeBf>>> divisoesPorPais, List<TimeBf> times) throws Exception {
        Map<Integer, TreeMap<Integer, Integer>> tamanhos = new HashMap<>(); // país -> divisão -> nº de times
        File[] cfgs = pastaConf.listFiles((d, n) -> n.endsWith(".cfg"));
        if (cfgs == null) return;
        for (File f : cfgs) {
            try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(f))) {
                est.ArrayLigaType ligas = (est.ArrayLigaType) in.readObject();
                for (Object o : ligas.a) {
                    est.ConfigLigaType c = (est.ConfigLigaType) o;
                    tamanhos.computeIfAbsent(c.getPais(), k -> new TreeMap<>()).put(c.getDivisao(), c.getnTimes());
                }
            } catch (IOException | ClassNotFoundException ex) {
                rel.println("(não consegui ler " + f.getName() + ")");
            }
        }

        rel.println();
        rel.println("== Verificação: divisões num jogo novo (simulação da ordem do jogo)");
        int certos = 0, errados = 0;
        for (Map.Entry<Integer, TreeMap<Integer, List<TimeBf>>> e : divisoesPorPais.entrySet()) {
            int pais = e.getKey();
            TreeMap<Integer, Integer> tam = tamanhos.get(pais);
            if (tam == null) {
                rel.println("   " + nomesPaises.get(pais) + ": o jogo não tem ligas nacionais configuradas para este país.");
                continue;
            }
            List<TimeBf> doPais = new ArrayList<>();
            for (TimeBf t : times) if (t.pais == pais && t.time != null) doPais.add(t);
            doPais.sort(Comparator.comparingInt((TimeBf t) -> t.nivel).reversed());
            Map<TimeBf, Integer> prevista = new HashMap<>();
            int pos = 0, ordem = 0;
            for (Map.Entry<Integer, Integer> d : tam.entrySet()) {
                ordem++;
                for (int k = 0; k < d.getValue() && pos < doPais.size(); k++) prevista.put(doPais.get(pos++), ordem);
            }
            List<String> problemas = new ArrayList<>();
            for (Map.Entry<Integer, List<TimeBf>> d : e.getValue().entrySet()) {
                for (TimeBf t : d.getValue()) {
                    Integer p = prevista.get(t);
                    // Times abaixo da última divisão do jogo podem ficar fora dela ou
                    // ocupar as vagas que sobrarem na última.
                    boolean abaixoDoJogo = d.getKey() > tam.size() && (p == null || p == tam.size());
                    if ((p != null && p.equals(d.getKey())) || abaixoDoJogo) {
                        certos++;
                    } else if (p != null || d.getKey() <= tam.size()) {
                        errados++;
                        problemas.add(t.nome + " (real " + d.getKey() + ", no jogo " + (p == null ? "fora das divisões" : p) + ")");
                    }
                }
            }
            StringBuilder cfg = new StringBuilder();
            for (Map.Entry<Integer, Integer> d : tam.entrySet()) cfg.append(d.getValue()).append(' ');
            rel.println("   " + nomesPaises.get(pais) + " (divisões do jogo: " + cfg.toString().trim() + " times): "
                + (problemas.isEmpty() ? "todos na divisão certa" : String.join(", ", problemas)));
        }
        rel.println("   Total: " + certos + " times na divisão certa, " + errados + " fora dela.");
        System.out.println("Verificação de divisões: " + certos + " certos, " + errados + " fora da divisão real (detalhes no relatório)");
    }

    // ------------------------------------------------------------------ gravação

    static void gravar(File origem, File destino, List<TimeBf> times) throws Exception {
        if (destino.exists()) {
            if (!new File(destino, MARCA).exists()) {
                throw new IllegalStateException("A pasta " + destino + " já existe e não foi gerada pelo atualizador; não vou sobrescrever.");
            }
            apagar(destino.toPath());
        }
        copiar(origem.toPath(), destino.toPath());
        Files.write(new File(destino, MARCA).toPath(), "Pasta gerada pelo atualizador de times.\n".getBytes(StandardCharsets.UTF_8));
        int gravados = 0;
        for (TimeBf bf : times) {
            if (!bf.alterado || bf.time == null) continue;
            bf.time.setNivel(bf.nivel);
            try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(new File(destino, bf.arquivo.getName())))) {
                out.writeObject(bf.time);
            }
            if (bf.novo) gravarImagens(destino, bf);
            gravados++;
        }
        System.out.println("Arquivos de time regravados: " + gravados);
    }

    static void copiar(Path de, Path para) throws IOException {
        Files.walkFileTree(de, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
                Files.createDirectories(para.resolve(de.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.copy(f, para.resolve(de.relativize(f)), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static void apagar(Path p) throws IOException {
        Files.walkFileTree(p, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    // ------------------------------------------------------------------ utilidades JSON

    @SuppressWarnings("unchecked")
    static Map<String, Object> mapa(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    static List<Object> lista(Object o) {
        return o == null ? new ArrayList<>() : (List<Object>) o;
    }

    static int inteiro(Object o) {
        return ((Number) o).intValue();
    }
}
