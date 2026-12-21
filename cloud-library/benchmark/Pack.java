import com.github.luben.zstd.Zstd;
class Pack {
    public static void main(String[] args) throws Exception {
        System.out.write(Zstd.compress(System.in.readAllBytes()));
        System.out.flush();
    }
}
