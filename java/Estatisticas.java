import java.io.File;
import java.io.FileInputStream;
import java.io.ObjectInputStream;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

// Estatísticas dos times atuais do Brasfoot, para calibrar o atualizador.
// Uso: java -cp "<classes>;_mod\original.jar" Estatisticas <pasta teams>
public class Estatisticas {
    public static void main(String[] args) throws Exception {
        File[] arquivos = new File(args[0]).listFiles((d, n) -> n.endsWith(".ban"));
        int times = 0, jogadores = 0, titulares = 0, estrelas = 0, tops = 0;
        Map<Integer, int[]> porNivel = new TreeMap<>();      // nivel -> [times, jogadores, estrelas, tops]
        Map<String, Integer> caracteristicas = new TreeMap<>(); // "pos:cr" -> contagem
        Map<Integer, Integer> hash = new TreeMap<>();
        Map<Integer, Integer> tamanho = new TreeMap<>();
        for (File f : arquivos) {
            e.t t;
            try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(f))) {
                t = (e.t) in.readObject();
            } catch (java.io.IOException ex) {
                System.out.println("ilegível: " + f.getName());
                continue;
            }
            times++;
            int[] n = porNivel.computeIfAbsent(t.getNivel(), k -> new int[4]);
            n[0]++;
            ArrayList lista = t.getJogadores();
            tamanho.merge(lista.size() / 5 * 5, 1, Integer::sum);
            for (Object o : lista) {
                e.g j = (e.g) o;
                jogadores++;
                n[1]++;
                if (j.getStatus() == 1) titulares++;
                if (j.isEstrela()) { estrelas++; n[2]++; }
                if (j.isTopMundial()) { tops++; n[3]++; }
                hash.merge(j.getHash(), 1, Integer::sum);
                caracteristicas.merge(j.getPosicao() + ":" + j.getCr1(), 1, Integer::sum);
                caracteristicas.merge(j.getPosicao() + ":" + j.getCr2(), 1, Integer::sum);
            }
        }
        System.out.printf("times %d, jogadores %d (%.1f por time), titulares %.1f por time, estrelas %d, top mundial %d%n",
            times, jogadores, jogadores / (double) times, titulares / (double) times, estrelas, tops);
        System.out.println("tamanho do elenco (faixas de 5): " + tamanho);
        System.out.println("hash: " + hash);
        System.out.println("por nível -> [times, jogadores, estrelas, tops]:");
        for (Map.Entry<Integer, int[]> e : porNivel.entrySet()) {
            int[] v = e.getValue();
            System.out.printf("  %2d: times %4d  estrelas %4d (%.2f/time)  tops %3d%n", e.getKey(), v[0], v[2], v[2] / (double) v[0], v[3]);
        }
        System.out.println("características por posição (pos:cr=n): " + caracteristicas);
    }
}
