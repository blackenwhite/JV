package topk;

public class BucketCount {
    public String postId;
    public long bucketEnd;
    public long count;

    public BucketCount() {}

    public BucketCount(String postId, long bucketEnd, long count) {
        this.postId = postId;
        this.bucketEnd = bucketEnd;
        this.count = count;
    }
}
