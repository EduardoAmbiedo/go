import java.io.File;
import java.io.FileInputStream;
import java.io.ObjectInputStream;

// Mostra a configuração dos estaduais (conf_estadual/*.ces): estado, divisão,
// fórmula e número de times; e a lista fixa do Paulista (aq.sO).
public class Estaduais {
    static java.util.List<?> lista(Object o) throws Exception {
        for (java.lang.reflect.Field f : o.getClass().getDeclaredFields()) {
            f.setAccessible(true);
            if (f.get(o) instanceof java.util.List) return (java.util.List<?>) f.get(o);
        }
        return java.util.Collections.singletonList(o);
    }

    public static void main(String[] args) throws Exception {
        new best.M(true);
        File[] arquivos = new File(args[0]).listFiles((d, n) -> n.endsWith(".ces"));
        java.util.Arrays.sort(arquivos);
        for (File f : arquivos) {
            try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(f))) {
                Object o = in.readObject();
                StringBuilder sb = new StringBuilder(f.getName() + ": ");
                for (Object c : lista(o)) {
                    est.ConfigEstadualType e = (est.ConfigEstadualType) c;
                    sb.append("[estado ").append(e.getId()).append(" div ").append(e.getDivisao())
                      .append(" fórmula ").append(e.getFormula()).append(" -> ").append(best.aq.sL[e.getFormula()][0]).append(" times] ");
                }
                System.out.println(sb);
            } catch (Exception ex) {
                System.out.println(f.getName() + ": " + ex);
            }
        }
        System.out.println("lista fixa do Paulista (aq.sO): " + String.join(", ", best.aq.sO));
    }
}
